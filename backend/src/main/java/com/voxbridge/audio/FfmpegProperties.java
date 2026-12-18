package com.voxbridge.audio;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "voxbridge.ffmpeg")
public record FfmpegProperties(
        String ffmpegPath,
        String ffprobePath,
        int chunkDurationSeconds,
        long timeoutSeconds
) {
}
