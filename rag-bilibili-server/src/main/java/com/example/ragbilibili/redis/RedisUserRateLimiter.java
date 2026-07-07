package com.example.ragbilibili.redis;

import com.example.ragbilibili.config.RagRedisProperties;
import com.example.ragbilibili.exception.BusinessException;
import com.example.ragbilibili.exception.ErrorCode;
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
public class RedisUserRateLimiter {
    private static final Logger log = LoggerFactory.getLogger(RedisUserRateLimiter.class);
    private static final String KEY_PREFIX = "rag:rate:";
    private static final DefaultRedisScript<Long> INCREMENT_SCRIPT = new DefaultRedisScript<>(
            "local current = redis.call('incr', KEYS[1]) " +
                    "if current == 1 then redis.call('pexpire', KEYS[1], ARGV[1]) end " +
                    "return current",
            Long.class
    );

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private RagRedisProperties ragRedisProperties;

    private final Map<String, LocalWindow> localWindows = new ConcurrentHashMap<>();

    public void checkVideoImport(Long userId) {
        check("video-import", userId, ragRedisProperties.getVideoImportRateLimit());
    }

    public void checkChat(Long userId) {
        check("chat", userId, ragRedisProperties.getChatRateLimit());
    }

    private void check(String scope, Long userId, RagRedisProperties.RateLimit limit) {
        String key = KEY_PREFIX + scope + ":" + userId;
        Long current;
        try {
            current = stringRedisTemplate.execute(
                    INCREMENT_SCRIPT,
                    Collections.singletonList(key),
                    String.valueOf(limit.getWindow().toMillis())
            );
        } catch (RuntimeException e) {
            if (!shouldUseLocalFallback(e)) {
                throw e;
            }
            log.warn("Redis rate limiter unavailable, using local fallback: key={}, cause={}", key, e.getMessage());
            current = incrementLocalWindow(key, limit);
        }
        if (current != null && current > limit.getCapacity()) {
            throw new BusinessException(ErrorCode.RATE_LIMIT_EXCEEDED);
        }
    }

    private long incrementLocalWindow(String key, RagRedisProperties.RateLimit limit) {
        long now = System.currentTimeMillis();
        long expireAtMillis = now + limit.getWindow().toMillis();
        LocalWindow window = localWindows.compute(key, (ignored, current) -> {
            if (current == null || current.isExpired(now)) {
                return new LocalWindow(1, expireAtMillis);
            }
            return current.increment();
        });
        return window == null ? 1 : window.count();
    }

    private boolean shouldUseLocalFallback(RuntimeException e) {
        return ragRedisProperties.isLocalFallbackEnabled()
                && (e instanceof RedisConnectionFailureException || e instanceof RedisSystemException);
    }

    private record LocalWindow(long count, long expireAtMillis) {
        private boolean isExpired(long now) {
            return now >= expireAtMillis;
        }

        private LocalWindow increment() {
            return new LocalWindow(count + 1, expireAtMillis);
        }
    }
}
