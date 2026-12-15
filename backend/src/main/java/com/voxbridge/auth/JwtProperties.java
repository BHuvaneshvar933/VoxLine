package com.voxbridge.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "voxbridge.security.jwt")
public record JwtProperties(
        String secret,
        long expirationMs
) {
}
