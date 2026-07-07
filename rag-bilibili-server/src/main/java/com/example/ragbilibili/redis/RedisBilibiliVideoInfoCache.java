package com.example.ragbilibili.redis;

import com.alibaba.cloud.ai.reader.bilibili.BilibiliVideoInfo;
import com.alibaba.cloud.ai.reader.bilibili.BilibiliVideoInfoCache;
import com.example.ragbilibili.config.RagRedisProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class RedisBilibiliVideoInfoCache implements BilibiliVideoInfoCache {
    private static final Logger log = LoggerFactory.getLogger(RedisBilibiliVideoInfoCache.class);
    private static final String KEY_PREFIX = "rag:bilibili:video-info:";

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RagRedisProperties ragRedisProperties;

    @Override
    public Optional<BilibiliVideoInfo> get(String bvid) {
        String cached;
        try {
            cached = stringRedisTemplate.opsForValue().get(key(bvid));
        } catch (Exception e) {
            log.warn("Failed to read bilibili video info cache: bvid={}, cause={}", bvid, e.getMessage());
            return Optional.empty();
        }
        if (cached == null || cached.isBlank()) {
            return Optional.empty();
        }

        try {
            return Optional.of(objectMapper.readValue(cached, BilibiliVideoInfo.class));
        } catch (Exception e) {
            log.warn("Failed to read cached bilibili video info: bvid={}", bvid, e);
            return Optional.empty();
        }
    }

    @Override
    public void put(String bvid, BilibiliVideoInfo videoInfo) {
        try {
            stringRedisTemplate.opsForValue().set(
                    key(bvid),
                    objectMapper.writeValueAsString(videoInfo),
                    ragRedisProperties.getVideoInfoCacheTtl()
            );
        } catch (Exception e) {
            log.warn("Failed to cache bilibili video info: bvid={}", bvid, e);
        }
    }

    private String key(String bvid) {
        return KEY_PREFIX + bvid;
    }
}
