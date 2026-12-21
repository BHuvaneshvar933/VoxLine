package com.voxbridge.processing;

import com.voxbridge.job.StageName;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
public class StageMetricsService {

    private final MeterRegistry meterRegistry;

    public StageMetricsService(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    public void recordStageDuration(StageName stage, String outcome, Duration duration) {
        Timer.builder("voxbridge.stage.duration")
                .description("Duration of VoxBridge processing stages")
                .tag("stage", stage.name())
                .tag("outcome", outcome)
                .register(meterRegistry)
                .record(duration);
    }

    public void incrementJobCompleted() {
        Counter.builder("voxbridge.jobs.completed")
                .description("Total completed video translation jobs")
                .register(meterRegistry)
                .increment();
    }

    public void incrementJobFailed(ErrorCategory category) {
        Counter.builder("voxbridge.jobs.failed")
                .description("Total failed video translation jobs")
                .tag("category", category.name())
                .register(meterRegistry)
                .increment();
    }
}
