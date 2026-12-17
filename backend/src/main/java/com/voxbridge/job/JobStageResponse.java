package com.voxbridge.job;

import java.time.Instant;
import java.util.UUID;

public record JobStageResponse(
        UUID id,
        StageName stageName,
        StageStatus status,
        int attemptCount,
        Instant startedAt,
        Instant completedAt,
        String errorMessage
) {
    public static JobStageResponse from(JobStage stage) {
        return new JobStageResponse(
                stage.getId(),
                stage.getStageName(),
                stage.getStatus(),
                stage.getAttemptCount(),
                stage.getStartedAt(),
                stage.getCompletedAt(),
                stage.getErrorMessage()
        );
    }
}
