package com.voxbridge.rendering;

import com.voxbridge.common.BadRequestException;
import com.voxbridge.common.InvalidStateException;
import com.voxbridge.common.ResourceNotFoundException;
import com.voxbridge.job.JobStatus;
import com.voxbridge.job.ProcessingJob;
import com.voxbridge.job.ProcessingJobRepository;
import com.voxbridge.job.StageName;
import com.voxbridge.processing.JobProgressPersistenceService;
import com.voxbridge.storage.StorageService;
import com.voxbridge.subtitle.SubtitleFile;
import com.voxbridge.subtitle.SubtitleFileRepository;
import com.voxbridge.subtitle.SubtitleFormat;
import com.voxbridge.video.VideoFile;
import com.voxbridge.video.VideoFileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;

@Service
public class VideoRenderingService {

    private static final Logger log = LoggerFactory.getLogger(VideoRenderingService.class);

    private final ProcessingJobRepository jobRepository;
    private final VideoFileRepository videoFileRepository;
    private final SubtitleFileRepository subtitleFileRepository;
    private final RenderedVideoRepository renderedVideoRepository;
    private final StorageService storageService;
    private final VideoProcessor videoProcessor;
    private final JobProgressPersistenceService progressService;

    public VideoRenderingService(
            ProcessingJobRepository jobRepository,
            VideoFileRepository videoFileRepository,
            SubtitleFileRepository subtitleFileRepository,
            RenderedVideoRepository renderedVideoRepository,
            StorageService storageService,
            VideoProcessor videoProcessor,
            JobProgressPersistenceService progressService
    ) {
        this.jobRepository = jobRepository;
        this.videoFileRepository = videoFileRepository;
        this.subtitleFileRepository = subtitleFileRepository;
        this.renderedVideoRepository = renderedVideoRepository;
        this.storageService = storageService;
        this.videoProcessor = videoProcessor;
        this.progressService = progressService;
    }

    /**
     * Renders a separate output video file with either SOFT switchable or HARD burned-in subtitles.
     * The original uploaded video is never modified.
     */
    public RenderedVideo renderForJob(UUID jobId, RenderMode mode) {
        if (mode == null || mode == RenderMode.NONE) {
            throw new BadRequestException("Render mode must be SOFT or HARD");
        }

        ProcessingJob job = jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found"));
        VideoFile video = videoFileRepository.findById(job.getVideoId())
                .orElseThrow(() -> new ResourceNotFoundException("Video not found"));
        SubtitleFile srtFile = subtitleFileRepository.findAllByJobIdOrderByFormatAsc(jobId).stream()
                .filter(f -> f.getFormat() == SubtitleFormat.SRT)
                .findFirst()
                .orElseThrow(() -> new InvalidStateException("SRT subtitles must be generated before rendering video"));

        Path workDir = null;
        try {
            workDir = Files.createTempDirectory("voxbridge-render-" + jobId + "-");
            Path localVideo = workDir.resolve("input." + video.getFormat());
            Path localSrt = workDir.resolve("subtitles.srt");
            String outputName = "final-video-" + mode.name().toLowerCase(Locale.ROOT) + ".mp4";
            Path localOutput = workDir.resolve(outputName);

            try (InputStream videoIn = storageService.download(video.getStorageKey())) {
                Files.copy(videoIn, localVideo, StandardCopyOption.REPLACE_EXISTING);
            }
            try (InputStream srtIn = storageService.download(srtFile.getStorageKey())) {
                Files.copy(srtIn, localSrt, StandardCopyOption.REPLACE_EXISTING);
            }

            videoProcessor.renderWithSubtitles(localVideo, localSrt, localOutput, mode, job.getTargetLanguage());
            long outputSize = Files.size(localOutput);

            String storageKey = String.format("jobs/%s/rendered/%s", jobId, outputName);
            storageService.uploadFile(storageKey, localOutput, "video/mp4");

            RenderedVideo rendered = renderedVideoRepository.findByJobIdAndRenderMode(jobId, mode)
                    .map(existing -> {
                        existing.setStorageKey(storageKey);
                        existing.setSize(outputSize);
                        return existing;
                    })
                    .orElseGet(() -> new RenderedVideo(jobId, mode, storageKey, outputSize));

            RenderedVideo saved = renderedVideoRepository.save(rendered);
            log.info("Rendered {} video for jobId={} size={} key={}", mode, jobId, outputSize, storageKey);
            return saved;
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to prepare files for video rendering", ex);
        } finally {
            cleanupTempDir(workDir);
        }
    }

    @Transactional
    public void requestOnDemandRender(UUID userId, UUID jobId, RenderMode mode) {
        if (mode == null || mode == RenderMode.NONE) {
            throw new BadRequestException("Render mode must be SOFT or HARD");
        }
        ProcessingJob job = jobRepository.findByIdAndUserId(jobId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found"));

        if (job.getStatus() != JobStatus.COMPLETED) {
            throw new InvalidStateException("Video rendering can only be started after translation completes");
        }

        boolean hasSrt = subtitleFileRepository.findAllByJobIdOrderByFormatAsc(jobId).stream()
                .anyMatch(f -> f.getFormat() == SubtitleFormat.SRT);
        if (!hasSrt) {
            throw new InvalidStateException("No SRT subtitle file found for this job");
        }

        job.setRenderMode(mode);
        jobRepository.save(job);
        progressService.startStage(jobId, StageName.VIDEO_RENDERING, "Rendering video with " + mode + " subtitles");
    }

    @Async("pipelineExecutor")
    public void executeOnDemandRenderAsync(UUID jobId, RenderMode mode) {
        MDC.put("jobId", jobId.toString());
        try {
            renderForJob(jobId, mode);
            progressService.completeStage(jobId, StageName.VIDEO_RENDERING, 100,
                    "Video rendered with " + mode + " subtitles");
        } catch (Exception ex) {
            log.error("On-demand video rendering failed for jobId={}: {}", jobId, ex.getMessage(), ex);
            progressService.failStageOnly(jobId, StageName.VIDEO_RENDERING, ex.getMessage());
        } finally {
            MDC.remove("jobId");
        }
    }

    @Transactional(readOnly = true)
    public List<RenderedVideoResponse> listRenderedVideos(UUID userId, UUID jobId) {
        verifyJobOwnership(userId, jobId);
        return renderedVideoRepository.findAllByJobIdOrderByCreatedAtDesc(jobId).stream()
                .map(RenderedVideoResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public RenderedDownload openRenderedDownload(UUID userId, UUID jobId, UUID renderId) {
        ProcessingJob job = verifyJobOwnership(userId, jobId);
        RenderedVideo rendered = renderedVideoRepository.findByIdAndJobId(renderId, job.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Rendered video not found"));

        String filename = String.format("voxbridge-%s-%s.mp4",
                job.getTargetLanguage(), rendered.getRenderMode().name().toLowerCase(Locale.ROOT));
        return new RenderedDownload(filename, rendered.getSize(), storageService.download(rendered.getStorageKey()));
    }

    private ProcessingJob verifyJobOwnership(UUID userId, UUID jobId) {
        return jobRepository.findByIdAndUserId(jobId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found"));
    }

    private void cleanupTempDir(Path tempDir) {
        if (tempDir == null || !Files.exists(tempDir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(tempDir)) {
            walk.sorted(Comparator.reverseOrder())
                    .forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException ignored) {
                        }
                    });
        } catch (IOException ignored) {
        }
    }

    public record RenderedDownload(String filename, long size, InputStream content) {
    }
}
