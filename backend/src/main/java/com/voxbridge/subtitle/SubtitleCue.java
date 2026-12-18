package com.voxbridge.subtitle;

import java.util.List;
import java.util.UUID;

public record SubtitleCue(
        int index,
        UUID transcriptSegmentId,
        double startTime,
        double endTime,
        List<String> lines,
        boolean needsReview
) {
    public String joinedText() {
        return String.join("\n", lines);
    }
}
