package com.voxbridge.notification;

import java.util.UUID;

public record JobProgressUpdatedEvent(UUID jobId) {
}
