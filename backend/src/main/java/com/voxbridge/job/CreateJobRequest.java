package com.voxbridge.job;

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

        Map<String, String> glossary
) {
    public CreateJobRequest(UUID videoId, String sourceLanguage, String targetLanguage) {
        this(videoId, sourceLanguage, targetLanguage, null);
    }
}
