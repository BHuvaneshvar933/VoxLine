package com.voxbridge.messaging;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxPublisherTest {

    @Mock
    private OutboxEventRepository outboxRepository;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    private OutboxPublisher outboxPublisher;

    @BeforeEach
    void setUp() {
        KafkaProperties props = new KafkaProperties(true, 3, 1, 1000, 50, 3, 1000, 2.0, 30000);
        outboxPublisher = new OutboxPublisher(outboxRepository, kafkaTemplate, props);
    }

    @Test
    void publishesPendingEventAndMarksPublished() {
        UUID jobId = UUID.randomUUID();
        OutboxEvent event = new OutboxEvent(jobId, KafkaTopics.VIDEO_UPLOADED, "VIDEO_UPLOADED", "{\"jobId\":\"1\"}");

        when(outboxRepository.findByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                eq(OutboxStatus.PENDING), any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(event));
        when(kafkaTemplate.send(KafkaTopics.VIDEO_UPLOADED, jobId.toString(), "{\"jobId\":\"1\"}"))
                .thenReturn(CompletableFuture.completedFuture(new SendResult<>(null, null)));

        outboxPublisher.publishPendingEvents();

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(event.getPublishedAt()).isNotNull();
        verify(outboxRepository).save(event);
    }

    @Test
    void schedulesBackoffWhenKafkaPublishFails() {
        UUID jobId = UUID.randomUUID();
        OutboxEvent event = new OutboxEvent(jobId, KafkaTopics.VIDEO_UPLOADED, "VIDEO_UPLOADED", "{\"jobId\":\"1\"}");
        Instant initialAttemptTime = event.getNextAttemptAt();

        when(outboxRepository.findByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                eq(OutboxStatus.PENDING), any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(event));
        CompletableFuture<SendResult<String, String>> failed = new CompletableFuture<>();
        failed.completeExceptionally(new RuntimeException("Broker unavailable"));
        when(kafkaTemplate.send(any(), any(), any())).thenReturn(failed);

        outboxPublisher.publishPendingEvents();

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(event.getAttemptCount()).isEqualTo(1);
        assertThat(event.getNextAttemptAt()).isAfter(initialAttemptTime);
        assertThat(event.getLastError()).contains("Broker unavailable");
    }
}
