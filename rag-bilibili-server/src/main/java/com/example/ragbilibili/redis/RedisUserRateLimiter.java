package com.example.ragbilibili.redis;

import com.example.ragbilibili.config.RagRedisProperties;
import com.example.ragbilibili.exception.BusinessException;
import com.example.ragbilibili.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.Collections;

@Service
public class RedisUserRateLimiter {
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

    public void checkVideoImport(Long userId) {
        check("video-import", userId, ragRedisProperties.getVideoImportRateLimit());
    }

    public void checkChat(Long userId) {
        check("chat", userId, ragRedisProperties.getChatRateLimit());
    }

    private void check(String scope, Long userId, RagRedisProperties.RateLimit limit) {
        Long current = stringRedisTemplate.execute(
                INCREMENT_SCRIPT,
                Collections.singletonList(KEY_PREFIX + scope + ":" + userId),
                String.valueOf(limit.getWindow().toMillis())
        );
        if (current != null && current > limit.getCapacity()) {
            throw new BusinessException(ErrorCode.RATE_LIMIT_EXCEEDED);
        }
    }
}
