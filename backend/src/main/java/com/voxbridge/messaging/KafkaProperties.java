package com.voxbridge.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "voxbridge.kafka")
public record KafkaProperties(
        boolean enabled,
        int partitions,
        int replicas,
        long outboxPollMs,
        int outboxBatchSize,
        int maxRetries,
        long initialBackoffMs,
        double backoffMultiplier,
        long maxBackoffMs
) {
}
