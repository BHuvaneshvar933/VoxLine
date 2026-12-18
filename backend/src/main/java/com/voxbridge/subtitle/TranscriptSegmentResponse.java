package com.voxbridge.subtitle;

import com.voxbridge.transcription.TranscriptSegment;

import java.util.UUID;

public record TranscriptSegmentResponse(
        UUID id,
        int segmentIndex,
        double startTime,
        double endTime,
        String originalText
) {
    public static TranscriptSegmentResponse from(TranscriptSegment segment) {
        return new TranscriptSegmentResponse(
                segment.getId(),
                segment.getSegmentIndex(),
                segment.getStartTime(),
                segment.getEndTime(),
                segment.getOriginalText()
        );
    }
}
