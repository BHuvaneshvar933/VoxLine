package com.voxbridge.job;

import com.voxbridge.rendering.RenderMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Map;
import java.util.UUID;

public record CreateJobRequest(
        @NotNull(message = "videoId is required")
        UUID videoId,

        @NotBlank(message = "sourceLanguage is required")
        @Size(max = 20, message = "sourceLanguage must not exceed 20 characters")
        String sourceLanguage,

        @NotBlank(message = "targetLanguage is required")
        @Size(max = 20, message = "targetLanguage must not exceed 20 characters")
        String targetLanguage,

        Map<String, String> glossary,

        RenderMode renderMode
) {
    public CreateJobRequest(UUID videoId, String sourceLanguage, String targetLanguage) {
        this(videoId, sourceLanguage, targetLanguage, null, RenderMode.NONE);
    }

    public CreateJobRequest(UUID videoId, String sourceLanguage, String targetLanguage, Map<String, String> glossary) {
        this(videoId, sourceLanguage, targetLanguage, glossary, RenderMode.NONE);
    }
}
