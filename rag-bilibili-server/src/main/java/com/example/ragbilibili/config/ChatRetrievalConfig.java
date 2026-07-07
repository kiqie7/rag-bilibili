package com.example.ragbilibili.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(ChatRetrievalProperties.class)
public class ChatRetrievalConfig {
}
