package com.voxbridge.transcription;

import java.util.List;

public record TranscriptionResult(
        String detectedLanguage,
        List<TranscriptSegmentData> segments
) {
}
