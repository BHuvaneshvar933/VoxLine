package com.voxbridge.job;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.audio.ChunkRef;
import com.voxbridge.common.BadRequestException;
import com.voxbridge.common.InvalidStateException;
import com.voxbridge.common.ResourceNotFoundException;
import com.voxbridge.messaging.KafkaTopics;
import com.voxbridge.messaging.OutboxService;
import com.voxbridge.messaging.PipelineEvent;
import com.voxbridge.notification.JobProgressUpdatedEvent;
import com.voxbridge.processing.PipelineConfig;
import com.voxbridge.processing.PipelineOrchestrator;
import com.voxbridge.video.VideoFile;
import com.voxbridge.video.VideoFileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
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
    private final OutboxService outboxService;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;

    public JobService(
            ProcessingJobRepository jobRepository,
            JobStageRepository stageRepository,
            JobEventRepository eventRepository,
            VideoFileRepository videoFileRepository,
            PipelineOrchestrator pipelineOrchestrator,
            PipelineConfig.PipelineProperties pipelineProperties,
            OutboxService outboxService,
            ObjectMapper objectMapper,
            ApplicationEventPublisher eventPublisher
    ) {
        this.jobRepository = jobRepository;
        this.stageRepository = stageRepository;
        this.eventRepository = eventRepository;
        this.videoFileRepository = videoFileRepository;
        this.pipelineOrchestrator = pipelineOrchestrator;
        this.pipelineProperties = pipelineProperties;
        this.outboxService = outboxService;
        this.objectMapper = objectMapper;
        this.eventPublisher = eventPublisher;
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
        if (request.renderMode() != null) {
            job.setRenderMode(request.renderMode());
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

        dispatchInitialStage(job, StageName.AUDIO_EXTRACTION);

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

        List<StageName> order = StageName.pipelineOrder();
        List<JobStage> stages = stageRepository.findAllByJobId(job.getId()).stream()
                .sorted(Comparator.comparingInt(s -> order.indexOf(s.getStageName())))
                .toList();

        int resumeIdx = 0;
        while (resumeIdx < stages.size()
                && (stages.get(resumeIdx).getStatus() == StageStatus.COMPLETED
                || stages.get(resumeIdx).getStatus() == StageStatus.SKIPPED)) {
            resumeIdx++;
        }
        if (resumeIdx >= stages.size()) {
            resumeIdx = 0;
        }

        StageName resumeStage = stages.get(resumeIdx).getStageName();
        for (int i = resumeIdx; i < stages.size(); i++) {
            JobStage stage = stages.get(i);
            stage.setStatus(StageStatus.PENDING);
            stage.setStartedAt(null);
            stage.setCompletedAt(null);
            stage.setErrorMessage(null);
        }
        stageRepository.saveAll(stages);

        int baseProgress = switch (resumeStage) {
            case AUDIO_EXTRACTION -> 0;
            case TRANSCRIPTION -> 25;
            case TRANSLATION -> 50;
            case SUBTITLE_GENERATION -> 75;
            case VIDEO_RENDERING -> 95;
        };
        job.setStatus(JobStatus.QUEUED);
        job.setProgress(baseProgress);
        jobRepository.save(job);

        eventRepository.save(new JobEvent(
                job.getId(),
                "JOB_RETRY_REQUESTED",
                "Job queued for retry from stage " + resumeStage.name()
        ));
        eventPublisher.publishEvent(new JobProgressUpdatedEvent(job.getId()));
        log.info("Retrying processing jobId={} userId={} resumeStage={}", jobId, userId, resumeStage);

        dispatchInitialStage(job, resumeStage);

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
        eventPublisher.publishEvent(new JobProgressUpdatedEvent(job.getId()));
        log.info("Cancelled processing jobId={} userId={}", jobId, userId);

        VideoFile video = videoFileRepository.findById(job.getVideoId()).orElse(null);
        return JobResponse.from(job, video, toOrderedStageResponses(stages));
    }

    private void dispatchInitialStage(ProcessingJob job, StageName startStage) {
        if (!pipelineProperties.autoStartOnJobCreate()) {
            return;
        }
        UUID jobId = job.getId();
        if (pipelineProperties.isKafkaMode()) {
            switch (startStage) {
                case AUDIO_EXTRACTION -> outboxService.enqueue(
                        jobId,
                        KafkaTopics.VIDEO_UPLOADED,
                        PipelineEvent.videoUploaded(jobId, job.getUserId(), job.getVideoId())
                );
                case TRANSCRIPTION -> outboxService.enqueue(
                        jobId,
                        KafkaTopics.AUDIO_EXTRACTED,
                        PipelineEvent.audioExtracted(
                                jobId,
                                job.getUserId(),
                                job.getVideoId(),
                                String.format("jobs/%s/audio/source.wav", jobId),
                                List.of(new ChunkRef(0, 0.0, String.format("jobs/%s/audio/source.wav", jobId)))
                        )
                );
                case TRANSLATION -> outboxService.enqueue(
                        jobId,
                        KafkaTopics.TRANSCRIPTION_COMPLETED,
                        PipelineEvent.transcriptionCompleted(
                                jobId,
                                job.getUserId(),
                                job.getVideoId(),
                                String.format("jobs/%s/transcripts/original.json", jobId)
                        )
                );
                case SUBTITLE_GENERATION -> outboxService.enqueue(
                        jobId,
                        KafkaTopics.TRANSLATION_COMPLETED,
                        PipelineEvent.translationCompleted(
                                jobId,
                                job.getUserId(),
                                job.getVideoId(),
                                String.format("jobs/%s/translations/translated.json", jobId)
                        )
                );
                case VIDEO_RENDERING -> outboxService.enqueue(
                        jobId,
                        KafkaTopics.SUBTITLES_GENERATED,
                        PipelineEvent.subtitlesGenerated(jobId, job.getUserId(), job.getVideoId())
                );
            }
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
