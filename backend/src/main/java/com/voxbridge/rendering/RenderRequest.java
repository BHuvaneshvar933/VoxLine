package com.voxbridge.rendering;

import jakarta.validation.constraints.NotNull;

public record RenderRequest(
        @NotNull(message = "renderMode is required")
        RenderMode mode
) {
}
