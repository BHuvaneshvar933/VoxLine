package com.voxbridge.subtitle;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.common.InvalidStateException;
import com.voxbridge.common.ResourceNotFoundException;
import com.voxbridge.job.JobEvent;
import com.voxbridge.job.JobEventRepository;
import com.voxbridge.job.JobStatus;
import com.voxbridge.job.ProcessingJob;
import com.voxbridge.job.ProcessingJobRepository;
import com.voxbridge.storage.StorageService;
import com.voxbridge.transcription.TranscriptSegment;
import com.voxbridge.transcription.TranscriptSegmentRepository;
import com.voxbridge.translation.TranslatedSegment;
import com.voxbridge.translation.TranslatedSegmentData;
import com.voxbridge.translation.TranslatedSegmentRepository;
import com.voxbridge.video.VideoFile;
import com.voxbridge.video.VideoFileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class SubtitleService {

    private static final Logger log = LoggerFactory.getLogger(SubtitleService.class);

    private final ProcessingJobRepository jobRepository;
    private final VideoFileRepository videoFileRepository;
    private final TranscriptSegmentRepository transcriptRepository;
    private final TranslatedSegmentRepository translatedRepository;
    private final SubtitleFileRepository subtitleFileRepository;
    private final JobEventRepository eventRepository;
    private final SubtitleEngine subtitleEngine;
    private final SubtitleFormatter subtitleFormatter;
    private final StorageService storageService;
    private final ObjectMapper objectMapper;

    public SubtitleService(
            ProcessingJobRepository jobRepository,
            VideoFileRepository videoFileRepository,
            TranscriptSegmentRepository transcriptRepository,
            TranslatedSegmentRepository translatedRepository,
            SubtitleFileRepository subtitleFileRepository,
            JobEventRepository eventRepository,
            SubtitleEngine subtitleEngine,
            SubtitleFormatter subtitleFormatter,
            StorageService storageService,
            ObjectMapper objectMapper
    ) {
        this.jobRepository = jobRepository;
        this.videoFileRepository = videoFileRepository;
        this.transcriptRepository = transcriptRepository;
        this.translatedRepository = translatedRepository;
        this.subtitleFileRepository = subtitleFileRepository;
        this.eventRepository = eventRepository;
        this.subtitleEngine = subtitleEngine;
        this.subtitleFormatter = subtitleFormatter;
        this.storageService = storageService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public List<SubtitleFile> generateAndSaveSubtitles(UUID jobId) {
        List<TranscriptSegment> transcripts = transcriptRepository.findAllByJobIdOrderBySegmentIndexAsc(jobId);
        if (transcripts.isEmpty()) {
            throw new IllegalStateException("Cannot generate subtitles without transcript segments for jobId=" + jobId);
        }

        List<UUID> transcriptIds = transcripts.stream().map(TranscriptSegment::getId).toList();
        Map<UUID, TranslatedSegment> translationsByTranscriptId = translatedRepository
                .findAllByTranscriptSegmentIdIn(transcriptIds)
                .stream()
                .collect(Collectors.toMap(TranslatedSegment::getTranscriptSegmentId, Function.identity()));

        List<SubtitleSegmentInput> inputs = transcripts.stream()
                .map(t -> {
                    TranslatedSegment tr = translationsByTranscriptId.get(t.getId());
                    String text = tr != null ? tr.getTranslatedText() : t.getOriginalText();
                    return new SubtitleSegmentInput(t.getId(), t.getSegmentIndex(), t.getStartTime(), t.getEndTime(), text);
                })
                .toList();

        SubtitleEngine.EngineOutput output = subtitleEngine.generateCues(inputs);

        // Persist needs_review flags on translated segments
        for (TranslatedSegment translated : translationsByTranscriptId.values()) {
            boolean flagged = output.flaggedTranscriptSegmentIds().contains(translated.getTranscriptSegmentId());
            translated.setNeedsReview(flagged);
        }
        translatedRepository.saveAll(translationsByTranscriptId.values());

        String srtContent = subtitleFormatter.toSrt(output.cues());
        String vttContent = subtitleFormatter.toVtt(output.cues());

        subtitleFileRepository.deleteAllByJobId(jobId);
        subtitleFileRepository.flush();

        SubtitleFile srtFile = uploadAndBuildRecord(jobId, SubtitleFormat.SRT, srtContent);
        SubtitleFile vttFile = uploadAndBuildRecord(jobId, SubtitleFormat.VTT, vttContent);

        List<SubtitleFile> saved = subtitleFileRepository.saveAll(List.of(srtFile, vttFile));
        log.info("Generated {} cues (flagged={}) and uploaded SRT/VTT for jobId={}",
                output.cues().size(), output.flaggedTranscriptSegmentIds().size(), jobId);
        return saved;
    }

    @Transactional
    public TranslatedSegmentResponse updateSegmentTranslation(
            UUID userId,
            UUID jobId,
            UUID segmentId,
            UpdateSegmentRequest request
    ) {
        ProcessingJob job = verifyJobOwnership(userId, jobId);
        if (job.getStatus() == JobStatus.PROCESSING || job.getStatus() == JobStatus.QUEUED) {
            throw new InvalidStateException("Cannot edit subtitles while job is active");
        }

        // Support matching either transcriptSegmentId or translatedSegmentId
        TranscriptSegment transcript = transcriptRepository.findByIdAndJobId(segmentId, jobId)
                .orElseGet(() -> translatedRepository.findById(segmentId)
                        .flatMap(tr -> transcriptRepository.findByIdAndJobId(tr.getTranscriptSegmentId(), jobId))
                        .orElseThrow(() -> new ResourceNotFoundException("Subtitle segment not found")));

        String updatedText = request.translatedText().trim();
        TranslatedSegment translated = translatedRepository.findByTranscriptSegmentId(transcript.getId())
                .orElseGet(() -> new TranslatedSegment(transcript.getId(), updatedText, false));
        translated.setTranslatedText(updatedText);

        SubtitleEngine.EngineOutput singleCheck = subtitleEngine.generateCues(List.of(
                new SubtitleSegmentInput(
                        transcript.getId(),
                        transcript.getSegmentIndex(),
                        transcript.getStartTime(),
                        transcript.getEndTime(),
                        updatedText
                )
        ));
        translated.setNeedsReview(singleCheck.flaggedTranscriptSegmentIds().contains(transcript.getId()));
        TranslatedSegment saved = translatedRepository.save(translated);

        return new TranslatedSegmentResponse(
                transcript.getId(),
                saved.getId(),
                transcript.getSegmentIndex(),
                transcript.getStartTime(),
                transcript.getEndTime(),
                transcript.getOriginalText(),
                saved.getTranslatedText(),
                saved.isNeedsReview()
        );
    }

    @Transactional
    public List<SubtitleFileResponse> regenerateSubtitles(UUID userId, UUID jobId) {
        ProcessingJob job = verifyJobOwnership(userId, jobId);
        if (job.getStatus() == JobStatus.PROCESSING || job.getStatus() == JobStatus.QUEUED) {
            throw new InvalidStateException("Cannot regenerate subtitles while job is active");
        }

        List<TranscriptSegment> transcripts = transcriptRepository.findAllByJobIdOrderBySegmentIndexAsc(jobId);
        if (transcripts.isEmpty()) {
            throw new InvalidStateException("No transcript segments available to regenerate subtitles");
        }

        Map<UUID, TranslatedSegment> translatedById = translatedRepository
                .findAllByTranscriptSegmentIdIn(transcripts.stream().map(TranscriptSegment::getId).toList())
                .stream()
                .collect(Collectors.toMap(TranslatedSegment::getTranscriptSegmentId, Function.identity()));

        List<TranslatedSegmentData> updatedArtifact = transcripts.stream()
                .map(t -> {
                    TranslatedSegment tr = translatedById.get(t.getId());
                    return new TranslatedSegmentData(t.getSegmentIndex(), tr != null ? tr.getTranslatedText() : t.getOriginalText());
                })
                .toList();
        uploadUpdatedTranslationArtifact(jobId, job.getSourceLanguage(), job.getTargetLanguage(), updatedArtifact);

        List<SubtitleFile> files = generateAndSaveSubtitles(jobId);
        eventRepository.save(new JobEvent(jobId, "SUBTITLES_REGENERATED", "Regenerated SRT and VTT after manual edits"));

        return files.stream().map(SubtitleFileResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<TranscriptSegmentResponse> getTranscript(UUID userId, UUID jobId) {
        verifyJobOwnership(userId, jobId);
        return transcriptRepository.findAllByJobIdOrderBySegmentIndexAsc(jobId).stream()
                .map(TranscriptSegmentResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TranslatedSegmentResponse> getTranslation(UUID userId, UUID jobId) {
        verifyJobOwnership(userId, jobId);
        List<TranscriptSegment> transcripts = transcriptRepository.findAllByJobIdOrderBySegmentIndexAsc(jobId);
        if (transcripts.isEmpty()) {
            return List.of();
        }
        Map<UUID, TranslatedSegment> translatedMap = translatedRepository
                .findAllByTranscriptSegmentIdIn(transcripts.stream().map(TranscriptSegment::getId).toList())
                .stream()
                .collect(Collectors.toMap(TranslatedSegment::getTranscriptSegmentId, Function.identity()));

        return transcripts.stream()
                .map(t -> {
                    TranslatedSegment tr = translatedMap.get(t.getId());
                    return new TranslatedSegmentResponse(
                            t.getId(),
                            tr != null ? tr.getId() : null,
                            t.getSegmentIndex(),
                            t.getStartTime(),
                            t.getEndTime(),
                            t.getOriginalText(),
                            tr != null ? tr.getTranslatedText() : "",
                            tr != null && tr.isNeedsReview()
                    );
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<SubtitleFileResponse> listSubtitles(UUID userId, UUID jobId) {
        verifyJobOwnership(userId, jobId);
        return subtitleFileRepository.findAllByJobIdOrderByFormatAsc(jobId).stream()
                .map(SubtitleFileResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public SubtitleDownload openSubtitleDownload(UUID userId, UUID jobId, UUID fileId) {
        ProcessingJob job = verifyJobOwnership(userId, jobId);
        SubtitleFile file = subtitleFileRepository.findByIdAndJobId(fileId, job.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Subtitle file not found"));

        InputStream stream = storageService.download(file.getStorageKey());
        String filename = String.format("voxbridge-%s.%s", job.getTargetLanguage(), file.getFormat().getExtension());
        return new SubtitleDownload(filename, file.getFormat().getMediaType(), stream);
    }

    @Transactional(readOnly = true)
    public VideoStreamDownload openJobVideoStream(UUID userId, UUID jobId) {
        ProcessingJob job = verifyJobOwnership(userId, jobId);
        VideoFile video = videoFileRepository.findByIdAndUserId(job.getVideoId(), userId)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found"));
        String contentType = switch (video.getFormat().toLowerCase()) {
            case "mov" -> "video/quicktime";
            case "mkv" -> "video/x-matroska";
            default -> "video/mp4";
        };
        return new VideoStreamDownload(video.getOriginalFilename(), contentType, video.getSize(), storageService.download(video.getStorageKey()));
    }

    private void uploadUpdatedTranslationArtifact(
            UUID jobId,
            String sourceLanguage,
            String targetLanguage,
            List<TranslatedSegmentData> segments
    ) {
        try {
            byte[] json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(Map.of(
                    "sourceLanguage", sourceLanguage,
                    "targetLanguage", targetLanguage,
                    "segments", segments
            ));
            String key = String.format("jobs/%s/translations/translated.json", jobId);
            storageService.upload(key, new ByteArrayInputStream(json), json.length, "application/json");
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to update translation JSON artifact", ex);
        }
    }

    private SubtitleFile uploadAndBuildRecord(UUID jobId, SubtitleFormat format, String content) {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        String key = String.format("jobs/%s/subtitles/output.%s", jobId, format.getExtension());
        storageService.upload(key, new ByteArrayInputStream(bytes), bytes.length, format.getMediaType());
        return new SubtitleFile(jobId, format, key);
    }

    private ProcessingJob verifyJobOwnership(UUID userId, UUID jobId) {
        return jobRepository.findByIdAndUserId(jobId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found"));
    }

    public record SubtitleDownload(String filename, String contentType, InputStream content) {
    }

    public record VideoStreamDownload(String filename, String contentType, long size, InputStream content) {
    }
}
