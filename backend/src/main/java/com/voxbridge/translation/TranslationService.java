package com.voxbridge.translation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.common.GroqAiProperties;
import com.voxbridge.storage.StorageService;
import com.voxbridge.transcription.TranscriptSegment;
import com.voxbridge.transcription.TranscriptSegmentData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class TranslationService {

    private static final Logger log = LoggerFactory.getLogger(TranslationService.class);
    private static final int CONTEXT_WINDOW_SIZE = 3;

    private final TranslationProvider translationProvider;
    private final TranslatedSegmentRepository translatedSegmentRepository;
    private final StorageService storageService;
    private final GroqAiProperties aiProperties;
    private final ObjectMapper objectMapper;

    public TranslationService(
            TranslationProvider translationProvider,
            TranslatedSegmentRepository translatedSegmentRepository,
            StorageService storageService,
            GroqAiProperties aiProperties,
            ObjectMapper objectMapper
    ) {
        this.translationProvider = translationProvider;
        this.translatedSegmentRepository = translatedSegmentRepository;
        this.storageService = storageService;
        this.aiProperties = aiProperties;
        this.objectMapper = objectMapper;
    }

    /**
     * Translates transcript segments in context-aware batches, persists translated_segments,
     * and uploads translated.json to object storage.
     */
    @Transactional
    public List<TranslatedSegment> translateAndPersist(
            UUID jobId,
            String sourceLanguage,
            String targetLanguage,
            List<TranscriptSegment> transcriptSegments,
            String glossaryJson
    ) {
        List<UUID> transcriptIds = transcriptSegments.stream().map(TranscriptSegment::getId).toList();
        if (!transcriptIds.isEmpty()) {
            translatedSegmentRepository.deleteAllByTranscriptSegmentIdIn(transcriptIds);
        }

        Map<String, String> glossary = parseGlossary(glossaryJson);
        List<TranscriptSegmentData> allData = transcriptSegments.stream()
                .map(s -> new TranscriptSegmentData(s.getSegmentIndex(), s.getStartTime(), s.getEndTime(), s.getOriginalText()))
                .toList();

        int batchSize = Math.max(1, aiProperties.translationBatchSize());
        Map<Integer, String> translatedByIndex = new LinkedHashMap<>();

        for (int start = 0; start < allData.size(); start += batchSize) {
            int end = Math.min(allData.size(), start + batchSize);
            List<TranscriptSegmentData> batch = allData.subList(start, end);
            int contextStart = Math.max(0, start - CONTEXT_WINDOW_SIZE);
            List<TranscriptSegmentData> context = start > 0
                    ? allData.subList(contextStart, start)
                    : List.of();

            List<TranslatedSegmentData> batchTranslations = translationProvider.translateBatch(
                    sourceLanguage,
                    targetLanguage,
                    batch,
                    context,
                    glossary
            );
            for (TranslatedSegmentData item : batchTranslations) {
                translatedByIndex.put(item.segmentId(), item.translatedText());
            }
        }

        List<TranslatedSegment> entities = new ArrayList<>(transcriptSegments.size());
        List<TranslatedSegmentData> artifactSegments = new ArrayList<>(transcriptSegments.size());
        for (TranscriptSegment seg : transcriptSegments) {
            String translatedText = translatedByIndex.get(seg.getSegmentIndex());
            entities.add(new TranslatedSegment(seg.getId(), translatedText, false));
            artifactSegments.add(new TranslatedSegmentData(seg.getSegmentIndex(), translatedText));
        }

        List<TranslatedSegment> saved = translatedSegmentRepository.saveAll(entities);
        uploadTranslationArtifact(jobId, sourceLanguage, targetLanguage, artifactSegments);
        log.info("Persisted {} translated segments for jobId={} ({} -> {})",
                saved.size(), jobId, sourceLanguage, targetLanguage);

        return saved;
    }

    private Map<String, String> parseGlossary(String glossaryJson) {
        if (glossaryJson == null || glossaryJson.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(glossaryJson, new TypeReference<>() {});
        } catch (Exception ex) {
            log.warn("Ignoring invalid glossary JSON: {}", ex.getMessage());
            return Collections.emptyMap();
        }
    }

    private void uploadTranslationArtifact(
            UUID jobId,
            String sourceLanguage,
            String targetLanguage,
            List<TranslatedSegmentData> segments
    ) {
        try {
            byte[] json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(Map.of(
                    "sourceLanguage", sourceLanguage,
                    "targetLanguage", targetLanguage,
                    "segments", segments
            ));
            String key = String.format("jobs/%s/translations/translated.json", jobId);
            storageService.upload(key, new ByteArrayInputStream(json), json.length, "application/json");
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize translation JSON artifact", ex);
        }
    }
}
