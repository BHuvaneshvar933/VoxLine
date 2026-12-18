package com.voxbridge.translation;

import com.voxbridge.transcription.TranscriptSegmentData;

import java.util.List;
import java.util.Map;

public interface TranslationProvider {

    List<TranslatedSegmentData> translateBatch(
            String sourceLanguage,
            String targetLanguage,
            List<TranscriptSegmentData> batch,
            List<TranscriptSegmentData> precedingContext,
            Map<String, String> glossary
    );
}
