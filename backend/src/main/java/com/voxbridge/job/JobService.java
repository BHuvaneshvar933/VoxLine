package com.voxbridge.job;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.common.BadRequestException;
import com.voxbridge.common.InvalidStateException;
import com.voxbridge.common.ResourceNotFoundException;
import com.voxbridge.processing.PipelineConfig;
import com.voxbridge.processing.PipelineOrchestrator;
import com.voxbridge.video.VideoFile;
import com.voxbridge.video.VideoFileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class JobService {

    private static final Logger log = LoggerFactory.getLogger(JobService.class);

    private final ProcessingJobRepository jobRepository;
    private final JobStageRepository stageRepository;
    private final JobEventRepository eventRepository;
    private final VideoFileRepository videoFileRepository;
    private final PipelineOrchestrator pipelineOrchestrator;
    private final PipelineConfig.PipelineProperties pipelineProperties;
    private final ObjectMapper objectMapper;

    public JobService(
            ProcessingJobRepository jobRepository,
            JobStageRepository stageRepository,
            JobEventRepository eventRepository,
            VideoFileRepository videoFileRepository,
            PipelineOrchestrator pipelineOrchestrator,
            PipelineConfig.PipelineProperties pipelineProperties,
            ObjectMapper objectMapper
    ) {
        this.jobRepository = jobRepository;
        this.stageRepository = stageRepository;
        this.eventRepository = eventRepository;
        this.videoFileRepository = videoFileRepository;
        this.pipelineOrchestrator = pipelineOrchestrator;
        this.pipelineProperties = pipelineProperties;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public JobResponse createJob(UUID userId, CreateJobRequest request) {
        VideoFile video = videoFileRepository.findByIdAndUserId(request.videoId(), userId)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found"));

        String sourceLang = request.sourceLanguage().trim().toLowerCase(Locale.ROOT);
        String targetLang = request.targetLanguage().trim().toLowerCase(Locale.ROOT);

        if ("auto".equals(targetLang)) {
            throw new BadRequestException("Target language cannot be 'auto'");
        }
        if (sourceLang.equals(targetLang)) {
            throw new BadRequestException("Source and target languages must be different");
        }

        ProcessingJob job = new ProcessingJob(
                userId,
                video.getId(),
                sourceLang,
                targetLang,
                JobStatus.QUEUED,
                0
        );
        if (request.glossary() != null && !request.glossary().isEmpty()) {
            job.setGlossaryJson(serializeGlossary(request.glossary()));
        }
        job = jobRepository.save(job);

        UUID jobId = job.getId();
        List<JobStage> stages = StageName.pipelineOrder().stream()
                .map(stageName -> new JobStage(jobId, stageName, StageStatus.PENDING))
                .toList();
        stageRepository.saveAll(stages);

        eventRepository.save(new JobEvent(
                jobId,
                "JOB_CREATED",
                "Job queued for translation (" + sourceLang + " -> " + targetLang + ")"
        ));

        log.info("Created processing jobId={} userId={} videoId={} ({} -> {})",
                jobId, userId, video.getId(), sourceLang, targetLang);

        schedulePipelineAfterCommit(jobId);

        return JobResponse.from(job, video, toOrderedStageResponses(stages));
    }

    @Transactional(readOnly = true)
    public List<JobResponse> listUserJobs(UUID userId) {
        List<ProcessingJob> jobs = jobRepository.findAllByUserIdOrderByCreatedAtDesc(userId);
        if (jobs.isEmpty()) {
            return List.of();
        }

        Map<UUID, VideoFile> videosById = videoFileRepository.findAllById(
                        jobs.stream().map(ProcessingJob::getVideoId).collect(Collectors.toSet())
                ).stream()
                .collect(Collectors.toMap(VideoFile::getId, Function.identity()));

        return jobs.stream()
                .map(job -> {
                    List<JobStageResponse> stages = toOrderedStageResponses(stageRepository.findAllByJobId(job.getId()));
                    return JobResponse.from(job, videosById.get(job.getVideoId()), stages);
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public JobResponse getJob(UUID userId, UUID jobId) {
        ProcessingJob job = findOwnedJob(userId, jobId);
        VideoFile video = videoFileRepository.findById(job.getVideoId()).orElse(null);
        List<JobStageResponse> stages = toOrderedStageResponses(stageRepository.findAllByJobId(job.getId()));
        return JobResponse.from(job, video, stages);
    }

    @Transactional(readOnly = true)
    public JobProgressResponse getJobProgress(UUID userId, UUID jobId) {
        ProcessingJob job = findOwnedJob(userId, jobId);
        List<JobStageResponse> stages = toOrderedStageResponses(stageRepository.findAllByJobId(job.getId()));
        List<JobEventResponse> events = eventRepository.findTop25ByJobIdOrderByCreatedAtDesc(job.getId())
                .stream()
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
    }

    @Transactional
    public JobResponse retryJob(UUID userId, UUID jobId) {
        ProcessingJob job = findOwnedJob(userId, jobId);
        if (job.getStatus() != JobStatus.FAILED && job.getStatus() != JobStatus.CANCELLED) {
            throw new InvalidStateException("Only FAILED or CANCELLED jobs can be retried");
        }

        job.setStatus(JobStatus.QUEUED);
        job.setProgress(0);
        jobRepository.save(job);

        List<JobStage> stages = stageRepository.findAllByJobId(job.getId());
        for (JobStage stage : stages) {
            stage.setStatus(StageStatus.PENDING);
            stage.setStartedAt(null);
            stage.setCompletedAt(null);
            stage.setErrorMessage(null);
        }
        stageRepository.saveAll(stages);

        eventRepository.save(new JobEvent(job.getId(), "JOB_RETRY_REQUESTED", "Job queued for retry"));
        log.info("Retrying processing jobId={} userId={}", jobId, userId);

        schedulePipelineAfterCommit(job.getId());

        VideoFile video = videoFileRepository.findById(job.getVideoId()).orElse(null);
        return JobResponse.from(job, video, toOrderedStageResponses(stages));
    }

    @Transactional
    public JobResponse cancelJob(UUID userId, UUID jobId) {
        ProcessingJob job = findOwnedJob(userId, jobId);
        if (job.getStatus() == JobStatus.COMPLETED || job.getStatus() == JobStatus.CANCELLED) {
            throw new InvalidStateException("Cannot cancel job in status " + job.getStatus());
        }

        job.setStatus(JobStatus.CANCELLED);
        jobRepository.save(job);

        List<JobStage> stages = stageRepository.findAllByJobId(job.getId());
        for (JobStage stage : stages) {
            if (stage.getStatus() == StageStatus.PENDING || stage.getStatus() == StageStatus.IN_PROGRESS) {
                stage.setStatus(StageStatus.CANCELLED);
            }
        }
        stageRepository.saveAll(stages);

        eventRepository.save(new JobEvent(job.getId(), "JOB_CANCELLED", "Job cancelled by user"));
        log.info("Cancelled processing jobId={} userId={}", jobId, userId);

        VideoFile video = videoFileRepository.findById(job.getVideoId()).orElse(null);
        return JobResponse.from(job, video, toOrderedStageResponses(stages));
    }

    private void schedulePipelineAfterCommit(UUID jobId) {
        if (!pipelineProperties.autoStartOnJobCreate()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    pipelineOrchestrator.executePipelineAsync(jobId);
                }
            });
        } else {
            pipelineOrchestrator.executePipelineAsync(jobId);
        }
    }

    private String serializeGlossary(Map<String, String> glossary) {
        try {
            return objectMapper.writeValueAsString(glossary);
        } catch (Exception ex) {
            throw new BadRequestException("Invalid glossary format");
        }
    }

    private ProcessingJob findOwnedJob(UUID userId, UUID jobId) {
        return jobRepository.findByIdAndUserId(jobId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found"));
    }

    private List<JobStageResponse> toOrderedStageResponses(List<JobStage> stages) {
        List<StageName> order = StageName.pipelineOrder();
        return stages.stream()
                .sorted(Comparator.comparingInt(s -> order.indexOf(s.getStageName())))
                .map(JobStageResponse::from)
                .toList();
    }
}
