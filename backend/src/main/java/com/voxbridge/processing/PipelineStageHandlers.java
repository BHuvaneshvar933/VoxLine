package com.voxbridge.processing;

import com.voxbridge.audio.AudioExtractionResult;
import com.voxbridge.audio.AudioExtractionService;
import com.voxbridge.audio.ChunkRef;
import com.voxbridge.job.ProcessingJob;
import com.voxbridge.job.ProcessingJobRepository;
import com.voxbridge.job.StageName;
import com.voxbridge.messaging.KafkaTopics;
import com.voxbridge.messaging.PipelineEvent;
import com.voxbridge.rendering.RenderMode;
import com.voxbridge.rendering.VideoRenderingService;
import com.voxbridge.storage.StorageService;
import com.voxbridge.subtitle.SubtitleFile;
import com.voxbridge.subtitle.SubtitleService;
import com.voxbridge.transcription.TranscriptSegment;
import com.voxbridge.transcription.TranscriptSegmentRepository;
import com.voxbridge.transcription.TranscriptionService;
import com.voxbridge.translation.TranslationService;
import com.voxbridge.video.VideoFile;
import com.voxbridge.video.VideoFileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Executes individual pipeline stages triggered by Kafka events, enforcing stage-level idempotency,
 * transactional outbox transitions, and temporary audio cleanup.
 */
@Service
public class PipelineStageHandlers {

    private static final Logger log = LoggerFactory.getLogger(PipelineStageHandlers.class);

    private final ProcessingJobRepository jobRepository;
    private final VideoFileRepository videoFileRepository;
    private final TranscriptSegmentRepository transcriptRepository;
    private final JobProgressPersistenceService progressService;
    private final AudioExtractionService audioExtractionService;
    private final TranscriptionService transcriptionService;
    private final TranslationService translationService;
    private final SubtitleService subtitleService;
    private final VideoRenderingService videoRenderingService;
    private final StorageService storageService;

    public PipelineStageHandlers(
            ProcessingJobRepository jobRepository,
            VideoFileRepository videoFileRepository,
            TranscriptSegmentRepository transcriptRepository,
            JobProgressPersistenceService progressService,
            AudioExtractionService audioExtractionService,
            TranscriptionService transcriptionService,
            TranslationService translationService,
            SubtitleService subtitleService,
            VideoRenderingService videoRenderingService,
            StorageService storageService
    ) {
        this.jobRepository = jobRepository;
        this.videoFileRepository = videoFileRepository;
        this.transcriptRepository = transcriptRepository;
        this.progressService = progressService;
        this.audioExtractionService = audioExtractionService;
        this.transcriptionService = transcriptionService;
        this.translationService = translationService;
        this.subtitleService = subtitleService;
        this.videoRenderingService = videoRenderingService;
        this.storageService = storageService;
    }

    public void handleVideoUploaded(PipelineEvent event) {
        UUID jobId = event.jobId();
        if (progressService.isCancelled(jobId) || progressService.isStageCompleted(jobId, StageName.AUDIO_EXTRACTION)) {
            return;
        }

        ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
        VideoFile video = videoFileRepository.findById(job.getVideoId()).orElseThrow();
        progressService.markJobProcessing(jobId);

        progressService.startStage(jobId, StageName.AUDIO_EXTRACTION, "Extracting and normalizing 16 kHz mono audio");
        AudioExtractionResult audioResult = null;
        try {
            audioResult = audioExtractionService.extractAndChunk(jobId, video.getStorageKey(), video.getFormat());
            progressService.updateVideoDuration(video.getId(), audioResult.totalDurationSeconds());

            List<ChunkRef> chunkRefs = audioResult.chunks().stream()
                    .map(c -> new ChunkRef(c.chunkIndex(), c.offsetSeconds(), c.storageKey()))
                    .toList();

            progressService.completeStageAndEnqueue(
                    jobId,
                    StageName.AUDIO_EXTRACTION,
                    25,
                    "Extracted audio (" + chunkRefs.size() + " chunk(s))",
                    KafkaTopics.AUDIO_EXTRACTED,
                    PipelineEvent.audioExtracted(jobId, job.getUserId(), job.getVideoId(), audioResult.audioStorageKey(), chunkRefs)
            );
        } finally {
            if (audioResult != null) {
                audioResult.cleanupTempDir();
            }
        }
    }

    public void handleAudioExtracted(PipelineEvent event) {
        UUID jobId = event.jobId();
        if (progressService.isCancelled(jobId) || progressService.isStageCompleted(jobId, StageName.TRANSCRIPTION)) {
            return;
        }

        ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
        progressService.markJobProcessing(jobId);
        progressService.startStage(jobId, StageName.TRANSCRIPTION, "Transcribing audio with Whisper");

        List<ChunkRef> chunks = event.chunks();
        if (chunks == null || chunks.isEmpty()) {
            chunks = List.of(new ChunkRef(0, 0.0, event.audioStorageKey()));
        }

        TranscriptionService.TranscriptionOutcome outcome =
                transcriptionService.transcribeAndPersistFromStorage(jobId, chunks, job.getSourceLanguage());
        progressService.updateDetectedSourceLanguage(jobId, outcome.detectedLanguage());

        String transcriptKey = String.format("jobs/%s/transcripts/original.json", jobId);
        progressService.completeStageAndEnqueue(
                jobId,
                StageName.TRANSCRIPTION,
                50,
                "Transcribed " + outcome.segments().size() + " segment(s)",
                KafkaTopics.TRANSCRIPTION_COMPLETED,
                PipelineEvent.transcriptionCompleted(jobId, job.getUserId(), job.getVideoId(), transcriptKey)
        );
    }

    public void handleTranscriptionCompleted(PipelineEvent event) {
        UUID jobId = event.jobId();
        if (progressService.isCancelled(jobId) || progressService.isStageCompleted(jobId, StageName.TRANSLATION)) {
            return;
        }

        ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
        progressService.markJobProcessing(jobId);
        progressService.startStage(jobId, StageName.TRANSLATION, "Translating transcript segments");

        List<TranscriptSegment> segments = transcriptRepository.findAllByJobIdOrderBySegmentIndexAsc(jobId);
        String sourceLang = "auto".equalsIgnoreCase(job.getSourceLanguage()) ? "en" : job.getSourceLanguage();
        translationService.translateAndPersist(
                jobId,
                sourceLang,
                job.getTargetLanguage(),
                segments,
                job.getGlossaryJson()
        );

        String translationKey = String.format("jobs/%s/translations/translated.json", jobId);
        progressService.completeStageAndEnqueue(
                jobId,
                StageName.TRANSLATION,
                75,
                "Translated into " + job.getTargetLanguage(),
                KafkaTopics.TRANSLATION_COMPLETED,
                PipelineEvent.translationCompleted(jobId, job.getUserId(), job.getVideoId(), translationKey)
        );
    }

    public void handleTranslationCompleted(PipelineEvent event) {
        UUID jobId = event.jobId();
        if (progressService.isCancelled(jobId) || progressService.isStageCompleted(jobId, StageName.SUBTITLE_GENERATION)) {
            return;
        }

        ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
        progressService.markJobProcessing(jobId);
        progressService.startStage(jobId, StageName.SUBTITLE_GENERATION, "Generating timed SRT and VTT subtitles");

        List<SubtitleFile> subtitles = subtitleService.generateAndSaveSubtitles(jobId);
        progressService.completeStageAndEnqueue(
                jobId,
                StageName.SUBTITLE_GENERATION,
                95,
                "Generated " + subtitles.size() + " subtitle file(s)",
                KafkaTopics.SUBTITLES_GENERATED,
                PipelineEvent.subtitlesGenerated(jobId, job.getUserId(), job.getVideoId())
        );
    }

    public void handleSubtitlesGenerated(PipelineEvent event) {
        UUID jobId = event.jobId();
        if (progressService.isCancelled(jobId) || progressService.isStageCompleted(jobId, StageName.VIDEO_RENDERING)) {
            return;
        }

        ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
        if (job.getRenderMode() == RenderMode.NONE) {
            progressService.skipStageAndEnqueue(
                    jobId,
                    StageName.VIDEO_RENDERING,
                    100,
                    "Video rendering skipped (subtitle-only export)",
                    KafkaTopics.JOB_COMPLETED,
                    PipelineEvent.jobCompleted(jobId, job.getUserId(), job.getVideoId())
            );
            return;
        }

        progressService.startStage(jobId, StageName.VIDEO_RENDERING,
                "Rendering video with " + job.getRenderMode() + " subtitles");
        videoRenderingService.renderForJob(jobId, job.getRenderMode());
        progressService.completeStageAndEnqueue(
                jobId,
                StageName.VIDEO_RENDERING,
                100,
                "Rendered video with " + job.getRenderMode() + " subtitles",
                KafkaTopics.JOB_COMPLETED,
                PipelineEvent.jobCompleted(jobId, job.getUserId(), job.getVideoId())
        );
    }

    public void handleJobCompleted(PipelineEvent event) {
        UUID jobId = event.jobId();
        progressService.completeJob(jobId);

        // Clean up temporary audio & chunk artifacts after successful completion
        try {
            storageService.deletePrefix(String.format("jobs/%s/audio/", jobId));
            log.info("Cleaned up temporary audio artifacts for completed jobId={}", jobId);
        } catch (Exception ex) {
            log.warn("Failed to clean up temporary audio artifacts for jobId={}: {}", jobId, ex.getMessage());
        }
    }

    public void handleJobFailed(PipelineEvent event) {
        UUID jobId = event.jobId();
        StageName stage = StageName.AUDIO_EXTRACTION;
        if (event.stageName() != null) {
            try {
                stage = StageName.valueOf(event.stageName());
            } catch (IllegalArgumentException ignored) {
            }
        }
        progressService.failStage(jobId, stage, event.errorMessage());
    }
}
