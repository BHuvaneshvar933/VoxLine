package com.voxbridge.messaging;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.voxbridge.audio.ChunkRef;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record PipelineEvent(
        UUID eventId,
        String eventType,
        UUID jobId,
        UUID userId,
        UUID videoId,
        String stageName,
        String audioStorageKey,
        List<ChunkRef> chunks,
        String transcriptStorageKey,
        String translationStorageKey,
        String errorMessage,
        Instant createdAt
) {
    public static PipelineEvent videoUploaded(UUID jobId, UUID userId, UUID videoId) {
        return new PipelineEvent(
                UUID.randomUUID(), "VIDEO_UPLOADED", jobId, userId, videoId,
                null, null, null, null, null, null, Instant.now()
        );
    }

    public static PipelineEvent audioExtracted(UUID jobId, UUID userId, UUID videoId, String audioStorageKey, List<ChunkRef> chunks) {
        return new PipelineEvent(
                UUID.randomUUID(), "AUDIO_EXTRACTED", jobId, userId, videoId,
                null, audioStorageKey, chunks, null, null, null, Instant.now()
        );
    }

    public static PipelineEvent transcriptionCompleted(UUID jobId, UUID userId, UUID videoId, String transcriptStorageKey) {
        return new PipelineEvent(
                UUID.randomUUID(), "TRANSCRIPTION_COMPLETED", jobId, userId, videoId,
                null, null, null, transcriptStorageKey, null, null, Instant.now()
        );
    }

    public static PipelineEvent translationCompleted(UUID jobId, UUID userId, UUID videoId, String translationStorageKey) {
        return new PipelineEvent(
                UUID.randomUUID(), "TRANSLATION_COMPLETED", jobId, userId, videoId,
                null, null, null, null, translationStorageKey, null, Instant.now()
        );
    }

    public static PipelineEvent subtitlesGenerated(UUID jobId, UUID userId, UUID videoId) {
        return new PipelineEvent(
                UUID.randomUUID(), "SUBTITLES_GENERATED", jobId, userId, videoId,
                null, null, null, null, null, null, Instant.now()
        );
    }

    public static PipelineEvent jobCompleted(UUID jobId, UUID userId, UUID videoId) {
        return new PipelineEvent(
                UUID.randomUUID(), "JOB_COMPLETED", jobId, userId, videoId,
                null, null, null, null, null, null, Instant.now()
        );
    }

    public static PipelineEvent jobFailed(UUID jobId, UUID userId, UUID videoId, String stageName, String errorMessage) {
        return new PipelineEvent(
                UUID.randomUUID(), "JOB_FAILED", jobId, userId, videoId,
                stageName, null, null, null, null, errorMessage, Instant.now()
        );
    }
}
