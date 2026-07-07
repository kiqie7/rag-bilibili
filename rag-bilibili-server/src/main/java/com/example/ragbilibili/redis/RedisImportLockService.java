package com.example.ragbilibili.redis;

import com.example.ragbilibili.config.RagRedisProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.Collections;

@Service
public class RedisImportLockService {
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

    public boolean tryLock(Long userId, String bvid, String owner) {
        Boolean locked = stringRedisTemplate.opsForValue()
                .setIfAbsent(key(userId, bvid), owner, ragRedisProperties.getVideoImportLockTtl());
        return Boolean.TRUE.equals(locked);
    }

    public void release(Long userId, String bvid, String owner) {
        stringRedisTemplate.execute(
                RELEASE_LOCK_SCRIPT,
                Collections.singletonList(key(userId, bvid)),
                owner
        );
    }

    private String key(Long userId, String bvid) {
        return KEY_PREFIX + userId + ":" + bvid;
    }
}
