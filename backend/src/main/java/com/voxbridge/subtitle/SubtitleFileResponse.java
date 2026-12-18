package com.voxbridge.subtitle;

import java.time.Instant;
import java.util.UUID;

public record SubtitleFileResponse(
        UUID id,
        SubtitleFormat format,
        String filename,
        Instant createdAt
) {
    public static SubtitleFileResponse from(SubtitleFile file) {
        return new SubtitleFileResponse(
                file.getId(),
                file.getFormat(),
                "subtitles." + file.getFormat().getExtension(),
                file.getCreatedAt()
        );
    }
}
