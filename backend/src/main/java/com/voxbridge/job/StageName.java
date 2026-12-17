package com.voxbridge.job;

import java.util.List;

public enum StageName {
    AUDIO_EXTRACTION,
    TRANSCRIPTION,
    TRANSLATION,
    SUBTITLE_GENERATION,
    VIDEO_RENDERING;

    public static List<StageName> pipelineOrder() {
        return List.of(
                AUDIO_EXTRACTION,
                TRANSCRIPTION,
                TRANSLATION,
                SUBTITLE_GENERATION,
                VIDEO_RENDERING
        );
    }
}
