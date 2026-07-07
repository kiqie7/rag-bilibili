package com.example.ragbilibili.redis;

import com.example.ragbilibili.config.RagRedisProperties;
import com.example.ragbilibili.exception.BusinessException;
import com.example.ragbilibili.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedisUserRateLimiterTest {

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @InjectMocks
    private RedisUserRateLimiter redisUserRateLimiter;

    private RagRedisProperties ragRedisProperties;

    @BeforeEach
    void setUp() {
        ragRedisProperties = new RagRedisProperties();
        ragRedisProperties.setVideoImportRateLimit(new RagRedisProperties.RateLimit(2, Duration.ofMinutes(1)));
        ReflectionTestUtils.setField(redisUserRateLimiter, "ragRedisProperties", ragRedisProperties);
    }

    @Test
    void checkVideoImportShouldUseLocalFallbackWhenRedisConnectionFails() {
        mockRedisRateLimitFailure();

        redisUserRateLimiter.checkVideoImport(1L);
        redisUserRateLimiter.checkVideoImport(1L);

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> redisUserRateLimiter.checkVideoImport(1L)
        );
        assertEquals(ErrorCode.RATE_LIMIT_EXCEEDED.getCode(), exception.getCode());
    }

    @Test
    void checkVideoImportShouldRethrowRedisExceptionWhenLocalFallbackDisabled() {
        ragRedisProperties.setLocalFallbackEnabled(false);
        mockRedisRateLimitFailure();

        assertThrows(RedisConnectionFailureException.class, () -> redisUserRateLimiter.checkVideoImport(1L));
    }

    @SuppressWarnings("unchecked")
    private void mockRedisRateLimitFailure() {
        when(stringRedisTemplate.execute(
                any(DefaultRedisScript.class),
                eq(List.of("rag:rate:video-import:1")),
                anyString()
        )).thenThrow(new RedisConnectionFailureException("NOAUTH Authentication required"));
    }
}
