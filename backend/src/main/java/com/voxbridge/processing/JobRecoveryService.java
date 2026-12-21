package com.voxbridge.processing;

import com.voxbridge.audio.ChunkRef;
import com.voxbridge.job.JobEvent;
import com.voxbridge.job.JobEventRepository;
import com.voxbridge.job.JobStage;
import com.voxbridge.job.JobStageRepository;
import com.voxbridge.job.JobStatus;
import com.voxbridge.job.ProcessingJob;
import com.voxbridge.job.ProcessingJobRepository;
import com.voxbridge.job.StageName;
import com.voxbridge.job.StageStatus;
import com.voxbridge.messaging.KafkaTopics;
import com.voxbridge.messaging.OutboxService;
import com.voxbridge.messaging.PipelineEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Recovers jobs left in PROCESSING if the application restarted mid-stage,
 * resuming from the first non-completed stage without losing prior stage progress.
 */
@Service
public class JobRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(JobRecoveryService.class);

    private final ProcessingJobRepository jobRepository;
    private final JobStageRepository stageRepository;
    private final JobEventRepository eventRepository;
    private final OutboxService outboxService;
    private final PipelineConfig.PipelineProperties pipelineProperties;

    public JobRecoveryService(
            ProcessingJobRepository jobRepository,
            JobStageRepository stageRepository,
            JobEventRepository eventRepository,
            OutboxService outboxService,
            PipelineConfig.PipelineProperties pipelineProperties
    ) {
        this.jobRepository = jobRepository;
        this.stageRepository = stageRepository;
        this.eventRepository = eventRepository;
        this.outboxService = outboxService;
        this.pipelineProperties = pipelineProperties;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        if (pipelineProperties.recoverOnStartup()) {
            recoverInterruptedJobs();
        }
    }

    @Transactional
    public int recoverInterruptedJobs() {
        List<ProcessingJob> stuckJobs = jobRepository.findAllByStatus(JobStatus.PROCESSING);
        if (stuckJobs.isEmpty()) {
            return 0;
        }

        List<StageName> order = StageName.pipelineOrder();
        int recovered = 0;

        for (ProcessingJob job : stuckJobs) {
            UUID jobId = job.getId();
            List<JobStage> stages = stageRepository.findAllByJobId(jobId).stream()
                    .sorted(Comparator.comparingInt(s -> order.indexOf(s.getStageName())))
                    .toList();

            JobStage resumeStageEntity = stages.stream()
                    .filter(s -> s.getStatus() != StageStatus.COMPLETED && s.getStatus() != StageStatus.SKIPPED)
                    .findFirst()
                    .orElse(null);

            if (resumeStageEntity == null) {
                job.setStatus(JobStatus.COMPLETED);
                job.setProgress(100);
                jobRepository.save(job);
                recovered++;
                continue;
            }

            resumeStageEntity.setStatus(StageStatus.PENDING);
            resumeStageEntity.setStartedAt(null);
            stageRepository.save(resumeStageEntity);

            job.setStatus(JobStatus.QUEUED);
            jobRepository.save(job);

            StageName resumeStage = resumeStageEntity.getStageName();
            eventRepository.save(new JobEvent(
                    jobId,
                    "JOB_RECOVERED_ON_STARTUP",
                    "Recovered interrupted job on startup; resuming from " + resumeStage.name()
            ));

            if (pipelineProperties.isKafkaMode()) {
                enqueueResumeEvent(job, resumeStage);
            }
            recovered++;
            log.info("Recovered interrupted jobId={} resuming from stage={}", jobId, resumeStage);
        }

        return recovered;
    }

    private void enqueueResumeEvent(ProcessingJob job, StageName resumeStage) {
        UUID jobId = job.getId();
        switch (resumeStage) {
            case AUDIO_EXTRACTION -> outboxService.enqueue(
                    jobId, KafkaTopics.VIDEO_UPLOADED,
                    PipelineEvent.videoUploaded(jobId, job.getUserId(), job.getVideoId())
            );
            case TRANSCRIPTION -> outboxService.enqueue(
                    jobId, KafkaTopics.AUDIO_EXTRACTED,
                    PipelineEvent.audioExtracted(
                            jobId, job.getUserId(), job.getVideoId(),
                            String.format("jobs/%s/audio/source.wav", jobId),
                            List.of(new ChunkRef(0, 0.0, String.format("jobs/%s/audio/source.wav", jobId)))
                    )
            );
            case TRANSLATION -> outboxService.enqueue(
                    jobId, KafkaTopics.TRANSCRIPTION_COMPLETED,
                    PipelineEvent.transcriptionCompleted(
                            jobId, job.getUserId(), job.getVideoId(),
                            String.format("jobs/%s/transcripts/original.json", jobId)
                    )
            );
            case SUBTITLE_GENERATION -> outboxService.enqueue(
                    jobId, KafkaTopics.TRANSLATION_COMPLETED,
                    PipelineEvent.translationCompleted(
                            jobId, job.getUserId(), job.getVideoId(),
                            String.format("jobs/%s/translations/translated.json", jobId)
                    )
            );
            case VIDEO_RENDERING -> outboxService.enqueue(
                    jobId, KafkaTopics.SUBTITLES_GENERATED,
                    PipelineEvent.subtitlesGenerated(jobId, job.getUserId(), job.getVideoId())
            );
        }
    }
}
