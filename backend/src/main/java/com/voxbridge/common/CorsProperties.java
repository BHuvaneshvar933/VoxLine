package com.voxbridge.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "voxbridge.cors")
public record CorsProperties(List<String> allowedOrigins) {
}
