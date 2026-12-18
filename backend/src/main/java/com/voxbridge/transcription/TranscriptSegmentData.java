package com.voxbridge.transcription;

public record TranscriptSegmentData(
        int index,
        double startSeconds,
        double endSeconds,
        String text
) {
}
