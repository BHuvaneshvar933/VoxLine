package com.voxbridge.job;

import com.voxbridge.rendering.RenderMode;
import com.voxbridge.video.VideoFile;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record JobResponse(
        UUID id,
        UUID videoId,
        String originalFilename,
        String videoFormat,
        long videoSize,
        Double videoDuration,
        String sourceLanguage,
        String targetLanguage,
        JobStatus status,
        int progress,
        RenderMode renderMode,
        Instant createdAt,
        Instant updatedAt,
        List<JobStageResponse> stages
) {
    public static JobResponse from(ProcessingJob job, VideoFile video, List<JobStageResponse> stages) {
        return new JobResponse(
                job.getId(),
                job.getVideoId(),
                video != null ? video.getOriginalFilename() : null,
                video != null ? video.getFormat() : null,
                video != null ? video.getSize() : 0L,
                video != null ? video.getDuration() : null,
                job.getSourceLanguage(),
                job.getTargetLanguage(),
                job.getStatus(),
                job.getProgress(),
                job.getRenderMode(),
                job.getCreatedAt(),
                job.getUpdatedAt(),
                stages
        );
    }
}
