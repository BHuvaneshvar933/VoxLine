package com.voxbridge.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "voxbridge.rate-limit")
public record RateLimitProperties(
        boolean enabled,
        int uploadRequestsPerMinute,
        int jobCreateRequestsPerMinute
) {
}
