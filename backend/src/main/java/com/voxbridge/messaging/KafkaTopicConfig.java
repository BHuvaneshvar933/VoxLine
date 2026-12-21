package com.voxbridge.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.common.ExternalProviderException;
import com.voxbridge.job.StageName;
import com.voxbridge.processing.ErrorCategory;
import com.voxbridge.processing.JobProgressPersistenceService;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;

@Configuration
@ConditionalOnProperty(name = "voxbridge.kafka.enabled", havingValue = "true")
public class KafkaTopicConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaTopicConfig.class);

    @Bean
    public NewTopic videoUploadedTopic(KafkaProperties props) {
        return buildTopic(KafkaTopics.VIDEO_UPLOADED, props);
    }

    @Bean
    public NewTopic audioExtractedTopic(KafkaProperties props) {
        return buildTopic(KafkaTopics.AUDIO_EXTRACTED, props);
    }

    @Bean
    public NewTopic transcriptionCompletedTopic(KafkaProperties props) {
        return buildTopic(KafkaTopics.TRANSCRIPTION_COMPLETED, props);
    }

    @Bean
    public NewTopic translationCompletedTopic(KafkaProperties props) {
        return buildTopic(KafkaTopics.TRANSLATION_COMPLETED, props);
    }

    @Bean
    public NewTopic subtitlesGeneratedTopic(KafkaProperties props) {
        return buildTopic(KafkaTopics.SUBTITLES_GENERATED, props);
    }

    @Bean
    public NewTopic jobCompletedTopic(KafkaProperties props) {
        return buildTopic(KafkaTopics.JOB_COMPLETED, props);
    }

    @Bean
    public NewTopic jobFailedTopic(KafkaProperties props) {
        return buildTopic(KafkaTopics.JOB_FAILED, props);
    }

    @Bean
    public NewTopic videoUploadedDlt(KafkaProperties props) {
        return buildTopic(KafkaTopics.dlt(KafkaTopics.VIDEO_UPLOADED), props);
    }

    @Bean
    public NewTopic audioExtractedDlt(KafkaProperties props) {
        return buildTopic(KafkaTopics.dlt(KafkaTopics.AUDIO_EXTRACTED), props);
    }

    @Bean
    public NewTopic transcriptionCompletedDlt(KafkaProperties props) {
        return buildTopic(KafkaTopics.dlt(KafkaTopics.TRANSCRIPTION_COMPLETED), props);
    }

    @Bean
    public NewTopic translationCompletedDlt(KafkaProperties props) {
        return buildTopic(KafkaTopics.dlt(KafkaTopics.TRANSLATION_COMPLETED), props);
    }

    @Bean
    public NewTopic subtitlesGeneratedDlt(KafkaProperties props) {
        return buildTopic(KafkaTopics.dlt(KafkaTopics.SUBTITLES_GENERATED), props);
    }

    @Bean
    public DefaultErrorHandler kafkaErrorHandler(
            KafkaTemplate<String, String> kafkaTemplate,
            KafkaProperties kafkaProperties,
            ObjectMapper objectMapper,
            JobProgressPersistenceService progressService
    ) {
        DeadLetterPublishingRecoverer dltPublisher = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, ex) -> new TopicPartition(KafkaTopics.dlt(record.topic()), -1)
        );

        ConsumerRecordRecoverer recoverer = (ConsumerRecord<?, ?> record, Exception ex) -> {
            Throwable root = unwrapException(ex);
            log.error("Routing message from topic={} offset={} to DLT after retries: {}",
                    record.topic(), record.offset(), root.getMessage());

            if (!KafkaTopics.JOB_FAILED.equals(record.topic()) && record.value() instanceof String payload) {
                try {
                    PipelineEvent event = objectMapper.readValue(payload, PipelineEvent.class);
                    StageName failedStage = mapTopicToStage(record.topic());
                    ErrorCategory category = ErrorCategory.classify(root);
                    progressService.failStage(event.jobId(), failedStage, root.getMessage(), category);
                    PipelineEvent failureEvent = PipelineEvent.jobFailed(
                            event.jobId(),
                            event.userId(),
                            event.videoId(),
                            failedStage.name(),
                            root.getMessage()
                    );
                    kafkaTemplate.send(
                            KafkaTopics.JOB_FAILED,
                            event.jobId().toString(),
                            objectMapper.writeValueAsString(failureEvent)
                    );
                } catch (Exception nested) {
                    log.warn("Could not publish JOB_FAILED for DLT record on {}: {}", record.topic(), nested.getMessage());
                }
            }
            dltPublisher.accept(record, ex);
        };

        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(
                Math.max(0, kafkaProperties.maxRetries())
        );
        backOff.setInitialInterval(Math.max(100L, kafkaProperties.initialBackoffMs()));
        backOff.setMultiplier(Math.max(1.0, kafkaProperties.backoffMultiplier()));
        backOff.setMaxInterval(Math.max(500L, kafkaProperties.maxBackoffMs()));

        DefaultErrorHandler errorHandler = new DefaultErrorHandler(recoverer, backOff);
        errorHandler.setClassifications(
                java.util.Map.of(IllegalArgumentException.class, false),
                true
        );
        errorHandler.addNotRetryableExceptions(IllegalStateException.class);
        return errorHandler;
    }

    private NewTopic buildTopic(String name, KafkaProperties props) {
        return TopicBuilder.name(name)
                .partitions(Math.max(1, props.partitions()))
                .replicas(Math.max(1, props.replicas()))
                .build();
    }

    private StageName mapTopicToStage(String topic) {
        return switch (topic) {
            case KafkaTopics.VIDEO_UPLOADED -> StageName.AUDIO_EXTRACTION;
            case KafkaTopics.AUDIO_EXTRACTED -> StageName.TRANSCRIPTION;
            case KafkaTopics.TRANSCRIPTION_COMPLETED -> StageName.TRANSLATION;
            case KafkaTopics.TRANSLATION_COMPLETED -> StageName.SUBTITLE_GENERATION;
            case KafkaTopics.SUBTITLES_GENERATED -> StageName.VIDEO_RENDERING;
            default -> StageName.AUDIO_EXTRACTION;
        };
    }

    private Throwable unwrapException(Throwable ex) {
        Throwable curr = ex;
        while (curr.getCause() != null && !(curr instanceof ExternalProviderException)) {
            curr = curr.getCause();
        }
        return curr;
    }
}
