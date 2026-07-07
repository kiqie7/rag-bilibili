package com.example.ragbilibili.redis;

import com.example.ragbilibili.config.RagRedisProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedisBilibiliVideoInfoCacheTest {

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @InjectMocks
    private RedisBilibiliVideoInfoCache cache;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(cache, "objectMapper", new ObjectMapper());
        ReflectionTestUtils.setField(cache, "ragRedisProperties", new RagRedisProperties());
    }

    @Test
    void getShouldReturnEmptyWhenRedisConnectionFails() {
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString()))
                .thenThrow(new RedisConnectionFailureException("NOAUTH Authentication required"));

        assertTrue(cache.get("BV1KMwgeKECx").isEmpty());
    }
}
