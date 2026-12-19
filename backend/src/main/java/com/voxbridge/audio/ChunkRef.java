package com.voxbridge.audio;

public record ChunkRef(
        int chunkIndex,
        double offsetSeconds,
        String storageKey
) {
}
