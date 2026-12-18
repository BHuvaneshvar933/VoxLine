package com.voxbridge.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "voxbridge.ai.groq")
public record GroqAiProperties(
        String baseUrl,
        String apiKey,
        String whisperModel,
        String llmModel,
        int translationBatchSize,
        int connectTimeoutSeconds,
        int readTimeoutSeconds
) {
}
