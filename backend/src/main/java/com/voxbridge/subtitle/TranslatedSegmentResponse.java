package com.voxbridge.subtitle;

import java.util.UUID;

public record TranslatedSegmentResponse(
        UUID transcriptSegmentId,
        UUID translatedSegmentId,
        int segmentIndex,
        double startTime,
        double endTime,
        String originalText,
        String translatedText,
        boolean needsReview
) {
}
