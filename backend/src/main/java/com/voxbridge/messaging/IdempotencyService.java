package com.voxbridge.messaging;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class IdempotencyService {

    private final ProcessedEventRepository processedEventRepository;

    public IdempotencyService(ProcessedEventRepository processedEventRepository) {
        this.processedEventRepository = processedEventRepository;
    }

    @Transactional(readOnly = true)
    public boolean isAlreadyProcessed(UUID eventId, String consumerGroup) {
        if (eventId == null) {
            return false;
        }
        return processedEventRepository.existsByEventIdAndConsumerGroup(eventId, consumerGroup);
    }

    @Transactional
    public void markProcessed(UUID eventId, String consumerGroup, String topic) {
        if (eventId == null) {
            return;
        }
        if (processedEventRepository.existsByEventIdAndConsumerGroup(eventId, consumerGroup)) {
            return;
        }
        try {
            processedEventRepository.saveAndFlush(new ProcessedEvent(eventId, consumerGroup, topic));
        } catch (DataIntegrityViolationException ignored) {
            // Concurrent delivery of the same eventId already recorded
        }
    }
}
