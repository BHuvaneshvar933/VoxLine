package com.voxbridge.notification;

import com.voxbridge.job.JobEventRepository;
import com.voxbridge.job.JobEventResponse;
import com.voxbridge.job.JobProgressResponse;
import com.voxbridge.job.JobStage;
import com.voxbridge.job.JobStageRepository;
import com.voxbridge.job.JobStageResponse;
import com.voxbridge.job.JobStatus;
import com.voxbridge.job.ProcessingJob;
import com.voxbridge.job.ProcessingJobRepository;
import com.voxbridge.job.StageName;
import com.voxbridge.job.StageStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Manages active Server-Sent Events (SSE) subscribers per jobId and pushes committed progress snapshots.
 */
@Component
public class JobSseRegistry {

    private static final Logger log = LoggerFactory.getLogger(JobSseRegistry.class);
    private static final long EMITTER_TIMEOUT_MS = 30 * 60 * 1000L;

    private final Map<UUID, CopyOnWriteArrayList<SseEmitter>> emittersByJob = new ConcurrentHashMap<>();
    private final ProcessingJobRepository jobRepository;
    private final JobStageRepository stageRepository;
    private final JobEventRepository eventRepository;

    public JobSseRegistry(
            ProcessingJobRepository jobRepository,
            JobStageRepository stageRepository,
            JobEventRepository eventRepository
    ) {
        this.jobRepository = jobRepository;
        this.stageRepository = stageRepository;
        this.eventRepository = eventRepository;
    }

    public SseEmitter subscribe(UUID jobId, JobProgressResponse initialSnapshot) {
        SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MS);
        CopyOnWriteArrayList<SseEmitter> list = emittersByJob.computeIfAbsent(jobId, id -> new CopyOnWriteArrayList<>());
        list.add(emitter);

        Runnable cleanup = () -> removeEmitter(jobId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(ex -> cleanup.run());

        try {
            emitter.send(SseEmitter.event()
                    .name("progress")
                    .data(initialSnapshot));
            if (initialSnapshot.status().isTerminal()) {
                emitter.complete();
            }
        } catch (IOException ex) {
            cleanup.run();
        }
        return emitter;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onJobProgressUpdated(JobProgressUpdatedEvent event) {
        List<SseEmitter> emitters = emittersByJob.get(event.jobId());
        if (emitters == null || emitters.isEmpty()) {
            return;
        }
        buildSnapshot(event.jobId()).ifPresent(snapshot -> broadcast(event.jobId(), snapshot));
    }

    public void broadcast(UUID jobId, JobProgressResponse snapshot) {
        List<SseEmitter> emitters = emittersByJob.get(jobId);
        if (emitters == null || emitters.isEmpty()) {
            return;
        }

        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event()
                        .name("progress")
                        .data(snapshot));
                if (snapshot.status().isTerminal()) {
                    emitter.complete();
                }
            } catch (Exception ex) {
                log.debug("Removing closed SSE emitter for jobId={}", jobId);
                removeEmitter(jobId, emitter);
            }
        }
    }

    private java.util.Optional<JobProgressResponse> buildSnapshot(UUID jobId) {
        return jobRepository.findById(jobId).map(job -> {
            List<StageName> order = StageName.pipelineOrder();
            List<JobStageResponse> stages = stageRepository.findAllByJobId(jobId).stream()
                    .sorted(Comparator.comparingInt(s -> order.indexOf(s.getStageName())))
                    .map(JobStageResponse::from)
                    .toList();
            List<JobEventResponse> events = eventRepository.findTop25ByJobIdOrderByCreatedAtDesc(jobId).stream()
                    .map(JobEventResponse::from)
                    .toList();
            StageName currentStage = stages.stream()
                    .filter(s -> s.status() == StageStatus.IN_PROGRESS)
                    .map(JobStageResponse::stageName)
                    .findFirst()
                    .orElseGet(() -> stages.stream()
                            .filter(s -> s.status() == StageStatus.PENDING)
                            .map(JobStageResponse::stageName)
                            .findFirst()
                            .orElse(null));
            return new JobProgressResponse(
                    job.getId(),
                    job.getStatus(),
                    job.getProgress(),
                    currentStage,
                    job.getUpdatedAt(),
                    stages,
                    events
            );
        });
    }

    private void removeEmitter(UUID jobId, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> list = emittersByJob.get(jobId);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                emittersByJob.remove(jobId, list);
            }
        }
    }
}
