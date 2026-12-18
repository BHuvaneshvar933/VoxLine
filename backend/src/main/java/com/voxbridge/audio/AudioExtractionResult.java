package com.voxbridge.audio;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

public record AudioExtractionResult(
        double totalDurationSeconds,
        String audioStorageKey,
        Path workingDir,
        List<AudioChunk> chunks
) {
    public void cleanupTempDir() {
        if (workingDir == null || !Files.exists(workingDir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(workingDir)) {
            walk.sorted(Comparator.reverseOrder())
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                        }
                    });
        } catch (IOException ignored) {
        }
    }
}
