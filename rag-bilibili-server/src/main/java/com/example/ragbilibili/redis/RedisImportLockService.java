package com.example.ragbilibili.redis;

import com.example.ragbilibili.config.RagRedisProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class RedisImportLockService {
    private static final Logger log = LoggerFactory.getLogger(RedisImportLockService.class);
    private static final String KEY_PREFIX = "rag:video:import:lock:";
    private static final DefaultRedisScript<Long> RELEASE_LOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then " +
                    "return redis.call('del', KEYS[1]) " +
                    "else return 0 end",
            Long.class
    );

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private RagRedisProperties ragRedisProperties;

    private final Map<String, LocalLock> localLocks = new ConcurrentHashMap<>();

    public boolean tryLock(Long userId, String bvid, String owner) {
        String key = key(userId, bvid);
        try {
            Boolean locked = stringRedisTemplate.opsForValue()
                    .setIfAbsent(key, owner, ragRedisProperties.getVideoImportLockTtl());
            return Boolean.TRUE.equals(locked);
        } catch (RuntimeException e) {
            if (!shouldUseLocalFallback(e)) {
                throw e;
            }
            log.warn("Redis import lock unavailable, using local fallback: key={}, cause={}", key, e.getMessage());
            return tryLocalLock(key, owner);
        }
    }

    public void release(Long userId, String bvid, String owner) {
        String key = key(userId, bvid);
        try {
            stringRedisTemplate.execute(
                    RELEASE_LOCK_SCRIPT,
                    Collections.singletonList(key),
                    owner
            );
        } catch (RuntimeException e) {
            if (!shouldUseLocalFallback(e)) {
                throw e;
            }
            log.warn("Redis import lock release unavailable, using local fallback: key={}, cause={}", key, e.getMessage());
        } finally {
            releaseLocalLock(key, owner);
        }
    }

    private String key(Long userId, String bvid) {
        return KEY_PREFIX + userId + ":" + bvid;
    }

    private boolean tryLocalLock(String key, String owner) {
        long expireAtMillis = System.currentTimeMillis() + ragRedisProperties.getVideoImportLockTtl().toMillis();
        LocalLock newLock = new LocalLock(owner, expireAtMillis);
        LocalLock existing = localLocks.compute(key, (ignored, current) -> {
            if (current == null || current.isExpired()) {
                return newLock;
            }
            return current;
        });
        return newLock == existing;
    }

    private void releaseLocalLock(String key, String owner) {
        localLocks.computeIfPresent(key, (ignored, current) -> owner.equals(current.owner()) ? null : current);
    }

    private boolean shouldUseLocalFallback(RuntimeException e) {
        return ragRedisProperties.isLocalFallbackEnabled()
                && (e instanceof RedisConnectionFailureException || e instanceof RedisSystemException);
    }

    private record LocalLock(String owner, long expireAtMillis) {
        private boolean isExpired() {
            return System.currentTimeMillis() >= expireAtMillis;
        }
    }
}
