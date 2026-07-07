package com.example.ragbilibili.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Data
@Component
@ConfigurationProperties(prefix = "rag.redis")
public class RagRedisProperties {
    private boolean localFallbackEnabled = true;
    private Duration videoImportLockTtl = Duration.ofHours(2);
    private Duration videoInfoCacheTtl = Duration.ofHours(24);
    private RateLimit videoImportRateLimit = new RateLimit(3, Duration.ofMinutes(1));
    private RateLimit chatRateLimit = new RateLimit(10, Duration.ofMinutes(1));

    @Data
    public static class RateLimit {
        private int capacity;
        private Duration window;

        public RateLimit() {
        }

        public RateLimit(int capacity, Duration window) {
            this.capacity = capacity;
            this.window = window;
        }
    }
}
