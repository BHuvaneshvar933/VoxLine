package com.voxbridge.processing;

import com.voxbridge.job.JobEvent;
import com.voxbridge.job.JobEventRepository;
import com.voxbridge.job.JobStage;
import com.voxbridge.job.JobStageRepository;
import com.voxbridge.job.JobStatus;
import com.voxbridge.job.ProcessingJob;
import com.voxbridge.job.ProcessingJobRepository;
import com.voxbridge.job.StageName;
import com.voxbridge.job.StageStatus;
import com.voxbridge.messaging.OutboxService;
import com.voxbridge.messaging.PipelineEvent;
import com.voxbridge.notification.JobProgressUpdatedEvent;
import com.voxbridge.video.VideoFile;
import com.voxbridge.video.VideoFileRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class JobProgressPersistenceService {

    private final ProcessingJobRepository jobRepository;
    private final JobStageRepository stageRepository;
    private final JobEventRepository eventRepository;
    private final VideoFileRepository videoFileRepository;
    private final OutboxService outboxService;
    private final ApplicationEventPublisher eventPublisher;
    private final StageMetricsService metricsService;

    public JobProgressPersistenceService(
            ProcessingJobRepository jobRepository,
            JobStageRepository stageRepository,
            JobEventRepository eventRepository,
            VideoFileRepository videoFileRepository,
            OutboxService outboxService,
            ApplicationEventPublisher eventPublisher,
            StageMetricsService metricsService
    ) {
        this.jobRepository = jobRepository;
        this.stageRepository = stageRepository;
        this.eventRepository = eventRepository;
        this.videoFileRepository = videoFileRepository;
        this.outboxService = outboxService;
        this.eventPublisher = eventPublisher;
        this.metricsService = metricsService;
    }

    @Transactional
    public void markJobProcessing(UUID jobId) {
        ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
        if (job.getStatus() == JobStatus.CANCELLED || job.getStatus() == JobStatus.COMPLETED) {
            return;
        }
        if (job.getStatus() != JobStatus.PROCESSING) {
            job.setStatus(JobStatus.PROCESSING);
            jobRepository.save(job);
            eventRepository.save(new JobEvent(jobId, "PIPELINE_STARTED", "Processing pipeline started"));
            eventPublisher.publishEvent(new JobProgressUpdatedEvent(jobId));
        }
    }

    @Transactional(readOnly = true)
    public boolean isCancelled(UUID jobId) {
        return jobRepository.findById(jobId)
                .map(j -> j.getStatus() == JobStatus.CANCELLED)
                .orElse(true);
    }

    @Transactional(readOnly = true)
    public boolean isStageCompleted(UUID jobId, StageName stageName) {
        return stageRepository.findByJobIdAndStageName(jobId, stageName)
                .map(s -> s.getStatus() == StageStatus.COMPLETED || s.getStatus() == StageStatus.SKIPPED)
                .orElse(false);
    }

    @Transactional
    public void startStage(UUID jobId, StageName stageName, String message) {
        JobStage stage = stageRepository.findByJobIdAndStageName(jobId, stageName).orElseThrow();
        stage.setStatus(StageStatus.IN_PROGRESS);
        stage.setAttemptCount(stage.getAttemptCount() + 1);
        stage.setStartedAt(Instant.now());
        stage.setCompletedAt(null);
        stage.setErrorMessage(null);
        stageRepository.save(stage);

        eventRepository.save(new JobEvent(jobId, stageName.name() + "_STARTED", message));
        eventPublisher.publishEvent(new JobProgressUpdatedEvent(jobId));
    }

    @Transactional
    public void completeStage(UUID jobId, StageName stageName, int progress, String message) {
        JobStage stage = stageRepository.findByJobIdAndStageName(jobId, stageName).orElseThrow();
        Instant now = Instant.now();
        stage.setStatus(StageStatus.COMPLETED);
        stage.setCompletedAt(now);
        stageRepository.save(stage);

        if (stage.getStartedAt() != null) {
            metricsService.recordStageDuration(stageName, "success", java.time.Duration.between(stage.getStartedAt(), now));
        }

        ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
        job.setProgress(progress);
        jobRepository.save(job);

        eventRepository.save(new JobEvent(jobId, stageName.name() + "_COMPLETED", message));
        eventPublisher.publishEvent(new JobProgressUpdatedEvent(jobId));
    }

    @Transactional
    public void completeStageAndEnqueue(
            UUID jobId,
            StageName stageName,
            int progress,
            String message,
            String nextTopic,
            PipelineEvent nextEvent
    ) {
        completeStage(jobId, stageName, progress, message);
        outboxService.enqueue(jobId, nextTopic, nextEvent);
    }

    @Transactional
    public void skipStage(UUID jobId, StageName stageName, int progress, String message) {
        JobStage stage = stageRepository.findByJobIdAndStageName(jobId, stageName).orElseThrow();
        stage.setStatus(StageStatus.SKIPPED);
        stage.setCompletedAt(Instant.now());
        stageRepository.save(stage);

        ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
        job.setProgress(progress);
        jobRepository.save(job);

        eventRepository.save(new JobEvent(jobId, stageName.name() + "_SKIPPED", message));
    }

    @Transactional
    public void skipStageAndEnqueue(
            UUID jobId,
            StageName stageName,
            int progress,
            String message,
            String nextTopic,
            PipelineEvent nextEvent
    ) {
        skipStage(jobId, stageName, progress, message);
        outboxService.enqueue(jobId, nextTopic, nextEvent);
    }

    @Transactional
    public void failStage(UUID jobId, StageName stageName, String errorMessage) {
        failStage(jobId, stageName, errorMessage, ErrorCategory.INTERNAL);
    }

    @Transactional
    public void failStage(UUID jobId, StageName stageName, String errorMessage, ErrorCategory category) {
        String safeMessage = errorMessage != null && !errorMessage.isBlank()
                ? (errorMessage.length() > 1000 ? errorMessage.substring(0, 1000) : errorMessage)
                : "Stage failed with unknown error";

        Instant now = Instant.now();
        stageRepository.findByJobIdAndStageName(jobId, stageName).ifPresent(stage -> {
            stage.setStatus(StageStatus.FAILED);
            stage.setCompletedAt(now);
            stage.setErrorMessage("[" + category.name() + "] " + safeMessage);
            stageRepository.save(stage);
            if (stage.getStartedAt() != null) {
                metricsService.recordStageDuration(stageName, "failure", java.time.Duration.between(stage.getStartedAt(), now));
            }
        });

        jobRepository.findById(jobId).ifPresent(job -> {
            if (job.getStatus() != JobStatus.CANCELLED && job.getStatus() != JobStatus.COMPLETED) {
                job.setStatus(JobStatus.FAILED);
                jobRepository.save(job);
                metricsService.incrementJobFailed(category);
            }
        });

        eventRepository.save(new JobEvent(jobId, "JOB_FAILED", stageName.name() + " [" + category.name() + "]: " + safeMessage));
        eventPublisher.publishEvent(new JobProgressUpdatedEvent(jobId));
    }

    @Transactional
    public void failStageOnly(UUID jobId, StageName stageName, String errorMessage) {
        String safeMessage = errorMessage != null && !errorMessage.isBlank()
                ? (errorMessage.length() > 1000 ? errorMessage.substring(0, 1000) : errorMessage)
                : "Stage failed with unknown error";

        stageRepository.findByJobIdAndStageName(jobId, stageName).ifPresent(stage -> {
            stage.setStatus(StageStatus.FAILED);
            stage.setCompletedAt(Instant.now());
            stage.setErrorMessage(safeMessage);
            stageRepository.save(stage);
        });

        eventRepository.save(new JobEvent(jobId, stageName.name() + "_FAILED", safeMessage));
        eventPublisher.publishEvent(new JobProgressUpdatedEvent(jobId));
    }

    @Transactional
    public void completeJob(UUID jobId) {
        ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
        if (job.getStatus() == JobStatus.CANCELLED) {
            return;
        }
        if (job.getStatus() != JobStatus.COMPLETED) {
            job.setStatus(JobStatus.COMPLETED);
            job.setProgress(100);
            jobRepository.save(job);
            metricsService.incrementJobCompleted();
            eventRepository.save(new JobEvent(jobId, "JOB_COMPLETED", "Subtitles generated and ready for download"));
            eventPublisher.publishEvent(new JobProgressUpdatedEvent(jobId));
        }
    }

    @Transactional
    public void updateVideoDuration(UUID videoId, double durationSeconds) {
        VideoFile video = videoFileRepository.findById(videoId).orElse(null);
        if (video != null) {
            video.setDuration(durationSeconds);
            videoFileRepository.save(video);
        }
    }

    @Transactional
    public void updateDetectedSourceLanguage(UUID jobId, String detectedLanguage) {
        if (detectedLanguage == null || detectedLanguage.isBlank()) {
            return;
        }
        ProcessingJob job = jobRepository.findById(jobId).orElse(null);
        if (job != null && "auto".equalsIgnoreCase(job.getSourceLanguage())) {
            job.setSourceLanguage(detectedLanguage);
            jobRepository.save(job);
        }
    }
}
