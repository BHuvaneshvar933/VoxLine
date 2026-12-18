package com.voxbridge.audio;

import com.voxbridge.storage.StorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class AudioExtractionService {

    private static final Logger log = LoggerFactory.getLogger(AudioExtractionService.class);

    private final StorageService storageService;
    private final ProcessRunner processRunner;
    private final FfmpegProperties properties;

    public AudioExtractionService(
            StorageService storageService,
            ProcessRunner processRunner,
            FfmpegProperties properties
    ) {
        this.storageService = storageService;
        this.processRunner = processRunner;
        this.properties = properties;
    }

    /**
     * Downloads the video from object storage, probes duration, extracts 16 kHz mono WAV audio,
     * and splits into offset-preserving chunks when longer than chunkDurationSeconds.
     */
    public AudioExtractionResult extractAndChunk(UUID jobId, String videoStorageKey, String videoFormat) {
        Path workDir = createWorkingDir(jobId);
        Path videoFile = workDir.resolve("input." + videoFormat);
        Path fullAudio = workDir.resolve("source.wav");

        try (InputStream videoStream = storageService.download(videoStorageKey)) {
            Files.copy(videoStream, videoFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            throw new AudioProcessingException("Failed to download source video for audio extraction", ex);
        }

        Duration timeout = Duration.ofSeconds(Math.max(30, properties.timeoutSeconds()));
        double durationSeconds = probeDurationSeconds(videoFile, timeout);

        List<String> extractCmd = List.of(
                properties.ffmpegPath(),
                "-y",
                "-i", videoFile.toString(),
                "-vn",
                "-ac", "1",
                "-ar", "16000",
                "-c:a", "pcm_s16le",
                fullAudio.toString()
        );
        ProcessRunner.ProcessResult extractResult = processRunner.run(extractCmd, timeout);
        if (extractResult.exitCode() != 0) {
            throw new AudioProcessingException("FFmpeg audio extraction failed: " + truncateOutput(extractResult.output()));
        }

        String audioStorageKey = String.format("jobs/%s/audio/source.wav", jobId);
        storageService.uploadFile(audioStorageKey, fullAudio, "audio/wav");

        List<AudioChunk> chunks = buildChunks(jobId, fullAudio, workDir, durationSeconds, timeout);
        log.info("Extracted audio jobId={} duration={}s chunks={}", jobId, durationSeconds, chunks.size());

        return new AudioExtractionResult(durationSeconds, audioStorageKey, workDir, chunks);
    }

    private double probeDurationSeconds(Path videoFile, Duration timeout) {
        List<String> probeCmd = List.of(
                properties.ffprobePath(),
                "-v", "error",
                "-show_entries", "format=duration",
                "-of", "default=noprint_wrappers=1:nokey=1",
                videoFile.toString()
        );
        ProcessRunner.ProcessResult result = processRunner.run(probeCmd, timeout);
        if (result.exitCode() != 0) {
            throw new AudioProcessingException("FFprobe failed to inspect video duration: " + truncateOutput(result.output()));
        }
        try {
            double parsed = Double.parseDouble(result.output().trim());
            if (parsed <= 0) {
                throw new AudioProcessingException("Video duration must be positive");
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw new AudioProcessingException("Unable to parse video duration from ffprobe output: " + result.output(), ex);
        }
    }

    private List<AudioChunk> buildChunks(
            UUID jobId,
            Path fullAudio,
            Path workDir,
            double durationSeconds,
            Duration timeout
    ) {
        int chunkSeconds = Math.max(30, properties.chunkDurationSeconds());
        if (durationSeconds <= chunkSeconds) {
            return List.of(new AudioChunk(
                    0,
                    0.0,
                    fullAudio,
                    String.format("jobs/%s/audio/source.wav", jobId)
            ));
        }

        List<AudioChunk> chunks = new ArrayList<>();
        int totalChunks = (int) Math.ceil(durationSeconds / chunkSeconds);

        for (int index = 0; index < totalChunks; index++) {
            double offsetSeconds = (double) index * chunkSeconds;
            Path chunkPath = workDir.resolve(String.format("chunk-%03d.wav", index));
            List<String> splitCmd = List.of(
                    properties.ffmpegPath(),
                    "-y",
                    "-ss", String.format(Locale.ROOT, "%.3f", offsetSeconds),
                    "-t", String.valueOf(chunkSeconds),
                    "-i", fullAudio.toString(),
                    "-c", "copy",
                    chunkPath.toString()
            );
            ProcessRunner.ProcessResult splitResult = processRunner.run(splitCmd, timeout);
            if (splitResult.exitCode() != 0) {
                throw new AudioProcessingException("FFmpeg audio chunking failed on chunk " + index + ": " + truncateOutput(splitResult.output()));
            }
            String chunkKey = String.format("jobs/%s/audio/chunks/chunk-%03d.wav", jobId, index);
            storageService.uploadFile(chunkKey, chunkPath, "audio/wav");
            chunks.add(new AudioChunk(index, offsetSeconds, chunkPath, chunkKey));
        }

        return chunks;
    }

    private Path createWorkingDir(UUID jobId) {
        try {
            return Files.createTempDirectory("voxbridge-job-" + jobId + "-");
        } catch (IOException ex) {
            throw new AudioProcessingException("Failed to create temp directory for audio extraction", ex);
        }
    }

    private String truncateOutput(String output) {
        if (output == null) {
            return "";
        }
        String trimmed = output.trim();
        return trimmed.length() > 400 ? trimmed.substring(trimmed.length() - 400) : trimmed;
    }
}
