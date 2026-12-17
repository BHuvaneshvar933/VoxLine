package com.voxbridge.video;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "voxbridge.video")
public record VideoProperties(
        long maxFileSizeBytes,
        List<String> allowedFormats
) {
}
