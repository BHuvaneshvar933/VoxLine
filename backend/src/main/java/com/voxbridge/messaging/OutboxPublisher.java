package com.voxbridge.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Periodically polls pending outbox_events and publishes them to Kafka with exponential backoff.
 */
@Component
@ConditionalOnProperty(name = "voxbridge.kafka.enabled", havingValue = "true")
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final int MAX_OUTBOX_ATTEMPTS = 10;

    private final OutboxEventRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final KafkaProperties kafkaProperties;

    public OutboxPublisher(
            OutboxEventRepository outboxRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            KafkaProperties kafkaProperties
    ) {
        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.kafkaProperties = kafkaProperties;
    }

    @Scheduled(fixedDelayString = "${voxbridge.kafka.outbox-poll-ms:1000}")
    @Transactional
    public void publishPendingEvents() {
        int batchSize = Math.max(1, kafkaProperties.outboxBatchSize());
        List<OutboxEvent> pending = outboxRepository.findByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                OutboxStatus.PENDING,
                Instant.now(),
                PageRequest.of(0, batchSize)
        );

        for (OutboxEvent event : pending) {
            MDC.put("jobId", event.getAggregateId().toString());
            try {
                kafkaTemplate.send(event.getTopic(), event.getAggregateId().toString(), event.getPayload())
                        .get(10, TimeUnit.SECONDS);
                event.setStatus(OutboxStatus.PUBLISHED);
                event.setPublishedAt(Instant.now());
                event.setLastError(null);
                outboxRepository.save(event);
                log.debug("Published outbox eventId={} type={} topic={}",
                        event.getId(), event.getEventType(), event.getTopic());
            } catch (Exception ex) {
                int attempts = event.getAttemptCount() + 1;
                event.setAttemptCount(attempts);
                event.setLastError(truncate(ex.getMessage()));
                if (attempts >= MAX_OUTBOX_ATTEMPTS) {
                    event.setStatus(OutboxStatus.FAILED);
                    log.error("Outbox eventId={} permanently failed after {} attempts", event.getId(), attempts, ex);
                } else {
                    long delayMs = Math.min(60_000L, 1_000L * (1L << Math.min(attempts, 6)));
                    event.setNextAttemptAt(Instant.now().plusMillis(delayMs));
                    log.warn("Outbox publish failed for eventId={} attempt={}; retrying in {}ms",
                            event.getId(), attempts, delayMs);
                }
                outboxRepository.save(event);
            } finally {
                MDC.remove("jobId");
            }
        }
    }

    private String truncate(String msg) {
        if (msg == null) return "Unknown publish error";
        return msg.length() > 1000 ? msg.substring(0, 1000) : msg;
    }
}
