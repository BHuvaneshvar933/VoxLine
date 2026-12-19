package com.voxbridge.transcription;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.audio.AudioChunk;
import com.voxbridge.audio.AudioExtractionResult;
import com.voxbridge.audio.ChunkRef;
import com.voxbridge.common.ExternalProviderException;
import com.voxbridge.storage.StorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

@Service
public class TranscriptionService {

    private static final Logger log = LoggerFactory.getLogger(TranscriptionService.class);

    private final TranscriptionProvider transcriptionProvider;
    private final TranscriptSegmentRepository segmentRepository;
    private final StorageService storageService;
    private final ObjectMapper objectMapper;

    public TranscriptionService(
            TranscriptionProvider transcriptionProvider,
            TranscriptSegmentRepository segmentRepository,
            StorageService storageService,
            ObjectMapper objectMapper
    ) {
        this.transcriptionProvider = transcriptionProvider;
        this.segmentRepository = segmentRepository;
        this.storageService = storageService;
        this.objectMapper = objectMapper;
    }

    /**
     * Transcribes local audio chunks (used by in-process orchestrator).
     */
    @Transactional
    public TranscriptionOutcome transcribeAndPersist(
            UUID jobId,
            AudioExtractionResult audioResult,
            String languageHint
    ) {
        List<ChunkInput> inputs = audioResult.chunks().stream()
                .map(c -> new ChunkInput(c.offsetSeconds(), c.localFilePath()))
                .toList();
        return transcribeInputs(jobId, inputs, languageHint);
    }

    /**
     * Downloads audio chunks from object storage, transcribes each chunk, shifts timestamps
     * by each chunk's global offset, persists segments, and cleans up temporary local files.
     */
    @Transactional
    public TranscriptionOutcome transcribeAndPersistFromStorage(
            UUID jobId,
            List<ChunkRef> chunks,
            String languageHint
    ) {
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("voxbridge-transcribe-" + jobId + "-");
            List<ChunkInput> inputs = new ArrayList<>(chunks.size());
            for (ChunkRef chunk : chunks) {
                Path localChunk = tempDir.resolve(String.format("chunk-%03d.wav", chunk.chunkIndex()));
                try (InputStream stream = storageService.download(chunk.storageKey())) {
                    Files.copy(stream, localChunk, StandardCopyOption.REPLACE_EXISTING);
                }
                inputs.add(new ChunkInput(chunk.offsetSeconds(), localChunk));
            }
            return transcribeInputs(jobId, inputs, languageHint);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to prepare audio chunks for transcription", ex);
        } finally {
            cleanupTempDir(tempDir);
        }
    }

    private TranscriptionOutcome transcribeInputs(
            UUID jobId,
            List<ChunkInput> chunks,
            String languageHint
    ) {
        segmentRepository.deleteAllByJobId(jobId);

        String resolvedLanguage = languageHint;
        List<TranscriptSegment> entities = new ArrayList<>();
        List<TranscriptSegmentData> globalSegments = new ArrayList<>();
        int globalIndex = 1;

        for (ChunkInput chunk : chunks) {
            TranscriptionResult chunkResult = transcriptionProvider.transcribe(chunk.localFilePath(), languageHint);
            if ((resolvedLanguage == null || "auto".equalsIgnoreCase(resolvedLanguage))
                    && chunkResult.detectedLanguage() != null) {
                resolvedLanguage = chunkResult.detectedLanguage();
            }

            double offset = chunk.offsetSeconds();
            for (TranscriptSegmentData seg : chunkResult.segments()) {
                double globalStart = roundMillis(seg.startSeconds() + offset);
                double globalEnd = roundMillis(Math.max(globalStart + 0.1, seg.endSeconds() + offset));
                String text = seg.text().trim();
                if (text.isEmpty()) {
                    continue;
                }

                TranscriptSegment entity = new TranscriptSegment(jobId, globalIndex, globalStart, globalEnd, text);
                entities.add(entity);
                globalSegments.add(new TranscriptSegmentData(globalIndex, globalStart, globalEnd, text));
                globalIndex++;
            }
        }

        if (entities.isEmpty()) {
            throw new ExternalProviderException("Transcription returned no speech segments", false);
        }

        List<TranscriptSegment> saved = segmentRepository.saveAll(entities);
        uploadTranscriptArtifact(jobId, resolvedLanguage, globalSegments);
        log.info("Persisted {} transcript segments for jobId={} language={}", saved.size(), jobId, resolvedLanguage);

        return new TranscriptionOutcome(resolvedLanguage, saved);
    }

    private void uploadTranscriptArtifact(UUID jobId, String language, List<TranscriptSegmentData> segments) {
        try {
            byte[] json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(Map.of(
                    "language", language != null ? language : "unknown",
                    "segments", segments
            ));
            String key = String.format("jobs/%s/transcripts/original.json", jobId);
            storageService.upload(key, new ByteArrayInputStream(json), json.length, "application/json");
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize transcript JSON artifact", ex);
        }
    }

    private void cleanupTempDir(Path tempDir) {
        if (tempDir == null || !Files.exists(tempDir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(tempDir)) {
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

    private double roundMillis(double seconds) {
        return Math.round(seconds * 1000.0) / 1000.0;
    }

    private record ChunkInput(double offsetSeconds, Path localFilePath) {
    }

    public record TranscriptionOutcome(String detectedLanguage, List<TranscriptSegment> segments) {
    }
}
