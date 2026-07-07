package com.example.ragbilibili.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "rag.chat-retrieval")
public class ChatRetrievalProperties {
    private int topK = 5;
    private double similarityThreshold = 0.5d;

    public int getTopK() {
        return Math.max(1, topK);
    }

    public void setTopK(int topK) {
        this.topK = topK;
    }

    public double getSimilarityThreshold() {
        if (similarityThreshold < 0) {
            return 0.0d;
        }
        if (similarityThreshold > 1) {
            return 1.0d;
        }
        return similarityThreshold;
    }

    public void setSimilarityThreshold(double similarityThreshold) {
        this.similarityThreshold = similarityThreshold;
    }
}
