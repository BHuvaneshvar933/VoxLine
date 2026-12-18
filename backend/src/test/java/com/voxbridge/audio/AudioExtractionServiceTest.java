package com.voxbridge.audio;

import com.voxbridge.storage.StorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AudioExtractionServiceTest {

    @Mock
    private StorageService storageService;

    @Test
    void splitsLongAudioIntoOffsetPreservingChunks() {
        ProcessRunner stubRunner = (cmd, timeout) -> {
            String exe = cmd.get(0);
            if ("ffprobe".equals(exe)) {
                return new ProcessRunner.ProcessResult(0, "1250.5\n");
            }
            // Create dummy output file expected at the last argument
            try {
                Path outPath = Path.of(cmd.get(cmd.size() - 1));
                Files.writeString(outPath, "wav-data");
            } catch (Exception ignored) {
            }
            return new ProcessRunner.ProcessResult(0, "");
        };

        when(storageService.download("users/u1/videos/v1.mp4"))
                .thenReturn(new ByteArrayInputStream("video".getBytes()));

        FfmpegProperties props = new FfmpegProperties("ffmpeg", "ffprobe", 600, 60);
        AudioExtractionService service = new AudioExtractionService(storageService, stubRunner, props);

        UUID jobId = UUID.randomUUID();
        AudioExtractionResult result = service.extractAndChunk(jobId, "users/u1/videos/v1.mp4", "mp4");

        try {
            assertThat(result.totalDurationSeconds()).isEqualTo(1250.5);
            List<AudioChunk> chunks = result.chunks();
            assertThat(chunks).hasSize(3);
            assertThat(chunks.get(0).offsetSeconds()).isEqualTo(0.0);
            assertThat(chunks.get(1).offsetSeconds()).isEqualTo(600.0);
            assertThat(chunks.get(2).offsetSeconds()).isEqualTo(1200.0);
            assertThat(chunks.get(2).storageKey()).isEqualTo("jobs/" + jobId + "/audio/chunks/chunk-002.wav");
        } finally {
            result.cleanupTempDir();
        }
    }
}
