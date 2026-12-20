package com.voxbridge.rendering;

import java.time.Instant;
import java.util.UUID;

public record RenderedVideoResponse(
        UUID id,
        RenderMode renderMode,
        String filename,
        long size,
        Instant createdAt
) {
    public static RenderedVideoResponse from(RenderedVideo rendered) {
        String filename = "voxbridge-" + rendered.getRenderMode().name().toLowerCase() + ".mp4";
        return new RenderedVideoResponse(
                rendered.getId(),
                rendered.getRenderMode(),
                filename,
                rendered.getSize(),
                rendered.getCreatedAt()
        );
    }
}
