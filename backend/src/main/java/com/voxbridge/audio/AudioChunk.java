package com.voxbridge.audio;

import java.nio.file.Path;

public record AudioChunk(
        int chunkIndex,
        double offsetSeconds,
        Path localFilePath,
        String storageKey
) {
}
