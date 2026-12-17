package com.voxbridge.job;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record JobProgressResponse(
        UUID jobId,
        JobStatus status,
        int progress,
        StageName currentStage,
        Instant updatedAt,
        List<JobStageResponse> stages,
        List<JobEventResponse> recentEvents
) {
}
