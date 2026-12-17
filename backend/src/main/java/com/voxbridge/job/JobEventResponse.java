package com.voxbridge.job;

import java.time.Instant;
import java.util.UUID;

public record JobEventResponse(
        UUID id,
        String eventType,
        String message,
        Instant createdAt
) {
    public static JobEventResponse from(JobEvent event) {
        return new JobEventResponse(
                event.getId(),
                event.getEventType(),
                event.getMessage(),
                event.getCreatedAt()
        );
    }
}
