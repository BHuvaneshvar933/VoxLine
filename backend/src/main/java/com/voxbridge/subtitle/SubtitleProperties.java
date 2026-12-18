package com.voxbridge.subtitle;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "voxbridge.subtitle")
public record SubtitleProperties(
        int maxLinesPerCue,
        int maxCharsPerLine,
        double minDurationSeconds,
        double maxDurationSeconds,
        double maxCharsPerSecond,
        double minGapSeconds
) {
}
