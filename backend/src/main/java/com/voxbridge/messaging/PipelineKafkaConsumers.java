package com.voxbridge.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.processing.PipelineStageHandlers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;

/**
 * Idempotent Kafka consumers for each stage of the VoxBridge processing pipeline.
 */
@Component
@ConditionalOnProperty(name = "voxbridge.kafka.enabled", havingValue = "true")
public class PipelineKafkaConsumers {

    private static final Logger log = LoggerFactory.getLogger(PipelineKafkaConsumers.class);
    private static final String CONSUMER_GROUP = "voxbridge-workers";

    private final ObjectMapper objectMapper;
    private final IdempotencyService idempotencyService;
    private final PipelineStageHandlers stageHandlers;

    public PipelineKafkaConsumers(
            ObjectMapper objectMapper,
            IdempotencyService idempotencyService,
            PipelineStageHandlers stageHandlers
    ) {
        this.objectMapper = objectMapper;
        this.idempotencyService = idempotencyService;
        this.stageHandlers = stageHandlers;
    }

    @KafkaListener(topics = KafkaTopics.VIDEO_UPLOADED, groupId = CONSUMER_GROUP)
    public void onVideoUploaded(String payload) {
        consumeIdempotently(KafkaTopics.VIDEO_UPLOADED, payload, stageHandlers::handleVideoUploaded);
    }

    @KafkaListener(topics = KafkaTopics.AUDIO_EXTRACTED, groupId = CONSUMER_GROUP)
    public void onAudioExtracted(String payload) {
        consumeIdempotently(KafkaTopics.AUDIO_EXTRACTED, payload, stageHandlers::handleAudioExtracted);
    }

    @KafkaListener(topics = KafkaTopics.TRANSCRIPTION_COMPLETED, groupId = CONSUMER_GROUP)
    public void onTranscriptionCompleted(String payload) {
        consumeIdempotently(KafkaTopics.TRANSCRIPTION_COMPLETED, payload, stageHandlers::handleTranscriptionCompleted);
    }

    @KafkaListener(topics = KafkaTopics.TRANSLATION_COMPLETED, groupId = CONSUMER_GROUP)
    public void onTranslationCompleted(String payload) {
        consumeIdempotently(KafkaTopics.TRANSLATION_COMPLETED, payload, stageHandlers::handleTranslationCompleted);
    }

    @KafkaListener(topics = KafkaTopics.SUBTITLES_GENERATED, groupId = CONSUMER_GROUP)
    public void onSubtitlesGenerated(String payload) {
        consumeIdempotently(KafkaTopics.SUBTITLES_GENERATED, payload, stageHandlers::handleSubtitlesGenerated);
    }

    @KafkaListener(topics = KafkaTopics.JOB_COMPLETED, groupId = CONSUMER_GROUP)
    public void onJobCompleted(String payload) {
        consumeIdempotently(KafkaTopics.JOB_COMPLETED, payload, stageHandlers::handleJobCompleted);
    }

    @KafkaListener(topics = KafkaTopics.JOB_FAILED, groupId = CONSUMER_GROUP)
    public void onJobFailed(String payload) {
        consumeIdempotently(KafkaTopics.JOB_FAILED, payload, stageHandlers::handleJobFailed);
    }

    void consumeIdempotently(String topic, String payload, Consumer<PipelineEvent> handler) {
        PipelineEvent event = parseEvent(topic, payload);
        MDC.put("jobId", event.jobId().toString());
        try {
            if (idempotencyService.isAlreadyProcessed(event.eventId(), CONSUMER_GROUP)) {
                log.info("Skipping duplicate Kafka event eventId={} topic={}", event.eventId(), topic);
                return;
            }
            handler.accept(event);
            idempotencyService.markProcessed(event.eventId(), CONSUMER_GROUP, topic);
        } finally {
            MDC.remove("jobId");
        }
    }

    private PipelineEvent parseEvent(String topic, String payload) {
        try {
            return objectMapper.readValue(payload, PipelineEvent.class);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Malformed Kafka event on topic " + topic, ex);
        }
    }
}
