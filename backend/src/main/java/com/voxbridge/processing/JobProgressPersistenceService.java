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
import com.voxbridge.video.VideoFile;
import com.voxbridge.video.VideoFileRepository;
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

    public JobProgressPersistenceService(
            ProcessingJobRepository jobRepository,
            JobStageRepository stageRepository,
            JobEventRepository eventRepository,
            VideoFileRepository videoFileRepository
    ) {
        this.jobRepository = jobRepository;
        this.stageRepository = stageRepository;
        this.eventRepository = eventRepository;
        this.videoFileRepository = videoFileRepository;
    }

    @Transactional
    public void markJobProcessing(UUID jobId) {
        ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
        if (job.getStatus() == JobStatus.CANCELLED) {
            return;
        }
        job.setStatus(JobStatus.PROCESSING);
        jobRepository.save(job);
        eventRepository.save(new JobEvent(jobId, "PIPELINE_STARTED", "Processing pipeline started"));
    }

    @Transactional(readOnly = true)
    public boolean isCancelled(UUID jobId) {
        return jobRepository.findById(jobId)
                .map(j -> j.getStatus() == JobStatus.CANCELLED)
                .orElse(true);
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
    }

    @Transactional
    public void completeStage(UUID jobId, StageName stageName, int progress, String message) {
        JobStage stage = stageRepository.findByJobIdAndStageName(jobId, stageName).orElseThrow();
        stage.setStatus(StageStatus.COMPLETED);
        stage.setCompletedAt(Instant.now());
        stageRepository.save(stage);

        ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
        job.setProgress(progress);
        jobRepository.save(job);

        eventRepository.save(new JobEvent(jobId, stageName.name() + "_COMPLETED", message));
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
    public void failStage(UUID jobId, StageName stageName, String errorMessage) {
        String safeMessage = errorMessage != null && !errorMessage.isBlank()
                ? (errorMessage.length() > 1000 ? errorMessage.substring(0, 1000) : errorMessage)
                : "Stage failed with unknown error";

        stageRepository.findByJobIdAndStageName(jobId, stageName).ifPresent(stage -> {
            stage.setStatus(StageStatus.FAILED);
            stage.setCompletedAt(Instant.now());
            stage.setErrorMessage(safeMessage);
            stageRepository.save(stage);
        });

        jobRepository.findById(jobId).ifPresent(job -> {
            if (job.getStatus() != JobStatus.CANCELLED) {
                job.setStatus(JobStatus.FAILED);
                jobRepository.save(job);
            }
        });

        eventRepository.save(new JobEvent(jobId, "JOB_FAILED", stageName.name() + ": " + safeMessage));
    }

    @Transactional
    public void completeJob(UUID jobId) {
        ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
        if (job.getStatus() == JobStatus.CANCELLED) {
            return;
        }
        job.setStatus(JobStatus.COMPLETED);
        job.setProgress(100);
        jobRepository.save(job);
        eventRepository.save(new JobEvent(jobId, "JOB_COMPLETED", "Subtitles generated and ready for download"));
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
