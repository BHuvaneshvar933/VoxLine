package com.voxbridge.transcription;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.audio.AudioChunk;
import com.voxbridge.audio.AudioExtractionResult;
import com.voxbridge.common.ExternalProviderException;
import com.voxbridge.storage.StorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
     * Transcribes every extracted audio chunk, shifts local timestamps by each chunk's global offset,
     * persists transcript segments in PostgreSQL, and uploads original.json to object storage.
     */
    @Transactional
    public TranscriptionOutcome transcribeAndPersist(
            UUID jobId,
            AudioExtractionResult audioResult,
            String languageHint
    ) {
        segmentRepository.deleteAllByJobId(jobId);

        String resolvedLanguage = languageHint;
        List<TranscriptSegment> entities = new ArrayList<>();
        List<TranscriptSegmentData> globalSegments = new ArrayList<>();
        int globalIndex = 1;

        for (AudioChunk chunk : audioResult.chunks()) {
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

    private double roundMillis(double seconds) {
        return Math.round(seconds * 1000.0) / 1000.0;
    }

    public record TranscriptionOutcome(String detectedLanguage, List<TranscriptSegment> segments) {
    }
}
