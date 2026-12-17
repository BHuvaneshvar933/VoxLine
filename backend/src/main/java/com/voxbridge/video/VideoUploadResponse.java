package com.voxbridge.video;

import java.time.Instant;
import java.util.UUID;

public record VideoUploadResponse(
        UUID id,
        String originalFilename,
        String format,
        long size,
        Double duration,
        String storageKey,
        Instant createdAt
) {
    public static VideoUploadResponse from(VideoFile videoFile) {
        return new VideoUploadResponse(
                videoFile.getId(),
                videoFile.getOriginalFilename(),
                videoFile.getFormat(),
                videoFile.getSize(),
                videoFile.getDuration(),
                videoFile.getStorageKey(),
                videoFile.getCreatedAt()
        );
    }
}
