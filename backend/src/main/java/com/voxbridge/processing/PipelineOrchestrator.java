package com.voxbridge.processing;

import com.voxbridge.audio.AudioExtractionResult;
import com.voxbridge.audio.AudioExtractionService;
import com.voxbridge.job.ProcessingJob;
import com.voxbridge.job.ProcessingJobRepository;
import com.voxbridge.job.StageName;
import com.voxbridge.rendering.RenderMode;
import com.voxbridge.rendering.VideoRenderingService;
import com.voxbridge.storage.StorageService;
import com.voxbridge.subtitle.SubtitleFile;
import com.voxbridge.subtitle.SubtitleService;
import com.voxbridge.transcription.TranscriptionService;
import com.voxbridge.translation.TranslationService;
import com.voxbridge.video.VideoFile;
import com.voxbridge.video.VideoFileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class PipelineOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(PipelineOrchestrator.class);

    private final ProcessingJobRepository jobRepository;
    private final VideoFileRepository videoFileRepository;
    private final JobProgressPersistenceService progressService;
    private final AudioExtractionService audioExtractionService;
    private final TranscriptionService transcriptionService;
    private final TranslationService translationService;
    private final SubtitleService subtitleService;
    private final VideoRenderingService videoRenderingService;
    private final StorageService storageService;

    public PipelineOrchestrator(
            ProcessingJobRepository jobRepository,
            VideoFileRepository videoFileRepository,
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
        this.progressService = progressService;
        this.audioExtractionService = audioExtractionService;
        this.transcriptionService = transcriptionService;
        this.translationService = translationService;
        this.subtitleService = subtitleService;
        this.videoRenderingService = videoRenderingService;
        this.storageService = storageService;
    }

    @Async("pipelineExecutor")
    public void executePipelineAsync(UUID jobId) {
        executePipeline(jobId);
    }

    public void executePipeline(UUID jobId) {
        MDC.put("jobId", jobId.toString());
        StageName currentStage = StageName.AUDIO_EXTRACTION;
        AudioExtractionResult audioResult = null;

        try {
            if (progressService.isCancelled(jobId)) {
                return;
            }

            ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
            VideoFile video = videoFileRepository.findById(job.getVideoId()).orElseThrow();
            progressService.markJobProcessing(jobId);

            // Stage 1: Audio Extraction
            currentStage = StageName.AUDIO_EXTRACTION;
            progressService.startStage(jobId, currentStage, "Extracting and normalizing 16 kHz mono audio");
            audioResult = audioExtractionService.extractAndChunk(jobId, video.getStorageKey(), video.getFormat());
            progressService.updateVideoDuration(video.getId(), audioResult.totalDurationSeconds());
            progressService.completeStage(jobId, currentStage, 25,
                    "Extracted audio (" + audioResult.chunks().size() + " chunk(s))");

            if (progressService.isCancelled(jobId)) {
                return;
            }

            // Stage 2: Speech Transcription
            currentStage = StageName.TRANSCRIPTION;
            progressService.startStage(jobId, currentStage, "Transcribing audio with Whisper");
            TranscriptionService.TranscriptionOutcome transcriptionOutcome =
                    transcriptionService.transcribeAndPersist(jobId, audioResult, job.getSourceLanguage());
            progressService.updateDetectedSourceLanguage(jobId, transcriptionOutcome.detectedLanguage());
            progressService.completeStage(jobId, currentStage, 50,
                    "Transcribed " + transcriptionOutcome.segments().size() + " segment(s)");

            if (progressService.isCancelled(jobId)) {
                return;
            }

            // Stage 3: Context-Aware Translation
            currentStage = StageName.TRANSLATION;
            progressService.startStage(jobId, currentStage, "Translating transcript segments");
            String sourceLanguage = transcriptionOutcome.detectedLanguage() != null
                    ? transcriptionOutcome.detectedLanguage()
                    : job.getSourceLanguage();
            translationService.translateAndPersist(
                    jobId,
                    sourceLanguage,
                    job.getTargetLanguage(),
                    transcriptionOutcome.segments(),
                    job.getGlossaryJson()
            );
            progressService.completeStage(jobId, currentStage, 75,
                    "Translated into " + job.getTargetLanguage());

            if (progressService.isCancelled(jobId)) {
                return;
            }

            // Stage 4: Subtitle Generation
            currentStage = StageName.SUBTITLE_GENERATION;
            progressService.startStage(jobId, currentStage, "Generating timed SRT and VTT subtitles");
            List<SubtitleFile> subtitles = subtitleService.generateAndSaveSubtitles(jobId);
            progressService.completeStage(jobId, currentStage, 95,
                    "Generated " + subtitles.size() + " subtitle file(s)");

            // Stage 5: Video Rendering (optional)
            currentStage = StageName.VIDEO_RENDERING;
            if (job.getRenderMode() == RenderMode.NONE) {
                progressService.skipStage(jobId, currentStage, 100,
                        "Video rendering skipped (subtitle-only export)");
            } else {
                progressService.startStage(jobId, currentStage,
                        "Rendering video with " + job.getRenderMode() + " subtitles");
                videoRenderingService.renderForJob(jobId, job.getRenderMode());
                progressService.completeStage(jobId, currentStage, 100,
                        "Rendered video with " + job.getRenderMode() + " subtitles");
            }
            progressService.completeJob(jobId);
            storageService.deletePrefix(String.format("jobs/%s/audio/", jobId));
            log.info("Pipeline completed successfully for jobId={}", jobId);
        } catch (Exception ex) {
            ErrorCategory category = ErrorCategory.classify(ex);
            log.error("Pipeline failed at stage={} category={} for jobId={}: {}",
                    currentStage, category, jobId, ex.getMessage(), ex);
            progressService.failStage(jobId, currentStage, ex.getMessage(), category);
        } finally {
            if (audioResult != null) {
                audioResult.cleanupTempDir();
            }
            MDC.remove("jobId");
        }
    }
}
