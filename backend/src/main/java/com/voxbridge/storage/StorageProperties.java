package com.voxbridge.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "voxbridge.storage")
public record StorageProperties(
        String provider,
        String endpoint,
        String region,
        String bucket,
        String accessKey,
        String secretKey,
        boolean pathStyleAccess,
        boolean autoCreateBucket,
        long presignExpirationMinutes,
        String localBaseDir
) {
}
