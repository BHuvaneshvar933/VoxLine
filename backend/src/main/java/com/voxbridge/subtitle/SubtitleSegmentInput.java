package com.voxbridge.subtitle;

import java.util.UUID;

public record SubtitleSegmentInput(
        UUID transcriptSegmentId,
        int segmentIndex,
        double startTime,
        double endTime,
        String translatedText
) {
}
