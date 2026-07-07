package com.example.ragbilibili.redis;

import com.example.ragbilibili.config.RagRedisProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedisImportLockServiceTest {

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @InjectMocks
    private RedisImportLockService redisImportLockService;

    private RagRedisProperties ragRedisProperties;

    @BeforeEach
    void setUp() {
        ragRedisProperties = new RagRedisProperties();
        ragRedisProperties.setVideoImportLockTtl(Duration.ofMinutes(5));
        ReflectionTestUtils.setField(redisImportLockService, "ragRedisProperties", ragRedisProperties);
    }

    @Test
    void tryLockShouldUseLocalFallbackWhenRedisConnectionFails() {
        mockRedisLockFailure();

        assertTrue(redisImportLockService.tryLock(1L, "BV1KMwgeKECx", "owner-1"));
        assertFalse(redisImportLockService.tryLock(1L, "BV1KMwgeKECx", "owner-2"));

        redisImportLockService.release(1L, "BV1KMwgeKECx", "owner-1");

        assertTrue(redisImportLockService.tryLock(1L, "BV1KMwgeKECx", "owner-2"));
    }

    @Test
    void tryLockShouldRethrowRedisExceptionWhenLocalFallbackDisabled() {
        ragRedisProperties.setLocalFallbackEnabled(false);
        mockRedisLockFailure();

        assertThrows(
                RedisConnectionFailureException.class,
                () -> redisImportLockService.tryLock(1L, "BV1KMwgeKECx", "owner-1")
        );
    }

    private void mockRedisLockFailure() {
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new RedisConnectionFailureException("NOAUTH Authentication required"));
    }
}
