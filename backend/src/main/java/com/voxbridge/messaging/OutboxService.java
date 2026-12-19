package com.voxbridge.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Persists domain events into outbox_events inside the caller's database transaction
 * so state changes and Kafka event publications never diverge.
 */
@Service
public class OutboxService {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    public OutboxService(OutboxEventRepository outboxEventRepository, ObjectMapper objectMapper) {
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public OutboxEvent enqueue(UUID aggregateId, String topic, PipelineEvent event) {
        try {
            String payload = objectMapper.writeValueAsString(event);
            return outboxEventRepository.save(new OutboxEvent(aggregateId, topic, event.eventType(), payload));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox payload for topic " + topic, ex);
        }
    }
}
