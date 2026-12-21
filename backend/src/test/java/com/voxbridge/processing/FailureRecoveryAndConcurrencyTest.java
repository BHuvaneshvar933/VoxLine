package com.voxbridge.processing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.audio.AudioChunk;
import com.voxbridge.audio.AudioExtractionResult;
import com.voxbridge.audio.AudioExtractionService;
import com.voxbridge.auth.RegisterRequest;
import com.voxbridge.common.ExternalProviderException;
import com.voxbridge.job.CreateJobRequest;
import com.voxbridge.job.JobEventRepository;
import com.voxbridge.job.JobStage;
import com.voxbridge.job.JobStageRepository;
import com.voxbridge.job.JobStatus;
import com.voxbridge.job.ProcessingJob;
import com.voxbridge.job.ProcessingJobRepository;
import com.voxbridge.job.StageName;
import com.voxbridge.job.StageStatus;
import com.voxbridge.storage.StorageException;
import com.voxbridge.subtitle.SubtitleFileRepository;
import com.voxbridge.subtitle.SubtitleService;
import com.voxbridge.transcription.TranscriptSegmentData;
import com.voxbridge.transcription.TranscriptionProvider;
import com.voxbridge.transcription.TranscriptionResult;
import com.voxbridge.translation.TranslatedSegmentData;
import com.voxbridge.translation.TranslationProvider;
import com.voxbridge.user.UserRepository;
import com.voxbridge.video.VideoFileRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FailureRecoveryAndConcurrencyTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PipelineOrchestrator pipelineOrchestrator;

    @Autowired
    private JobRecoveryService jobRecoveryService;

    @Autowired
    private SubtitleService subtitleService;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private ProcessingJobRepository jobRepository;

    @Autowired
    private JobStageRepository stageRepository;

    @Autowired
    private JobEventRepository eventRepository;

    @Autowired
    private SubtitleFileRepository subtitleFileRepository;

    @Autowired
    private VideoFileRepository videoFileRepository;

    @Autowired
    private UserRepository userRepository;

    @MockitoBean
    private AudioExtractionService audioExtractionService;

    @MockitoBean
    private TranscriptionProvider transcriptionProvider;

    @MockitoBean
    private TranslationProvider translationProvider;

    @BeforeEach
    void cleanDb() {
        subtitleFileRepository.deleteAll();
        eventRepository.deleteAll();
        stageRepository.deleteAll();
        jobRepository.deleteAll();
        videoFileRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void handlesTranscriptionFailureTranslationTimeoutStorageOutageAndCancellationMidFlight() throws Exception {
        String token = registerAndGetToken("failure@voxbridge.dev");
        UUID videoId = uploadSampleVideo(token);

        // 1. Storage outage during audio extraction -> STORAGE category
        UUID storageFailJobId = createJob(token, videoId, "en", "hi");
        doThrow(new StorageException("MinIO connection refused"))
                .when(audioExtractionService).extractAndChunk(any(), anyString(), anyString());
        pipelineOrchestrator.executePipeline(storageFailJobId);

        JobStage audioStage = stageRepository.findByJobIdAndStageName(storageFailJobId, StageName.AUDIO_EXTRACTION).orElseThrow();
        assertThat(audioStage.getStatus()).isEqualTo(StageStatus.FAILED);
        assertThat(audioStage.getErrorMessage()).startsWith("[STORAGE]");

        // 2. Transcription API failure -> TRANSIENT_PROVIDER category
        UUID transcribeFailJobId = createJob(token, videoId, "en", "te");
        stubAudioSuccess();
        when(transcriptionProvider.transcribe(any(Path.class), anyString()))
                .thenThrow(new ExternalProviderException("Whisper 503 Service Unavailable", true));
        pipelineOrchestrator.executePipeline(transcribeFailJobId);

        JobStage transcribeStage = stageRepository.findByJobIdAndStageName(transcribeFailJobId, StageName.TRANSCRIPTION).orElseThrow();
        assertThat(transcribeStage.getStatus()).isEqualTo(StageStatus.FAILED);
        assertThat(transcribeStage.getErrorMessage()).startsWith("[TRANSIENT_PROVIDER]");

        // 3. Translation API timeout -> TRANSIENT_PROVIDER category
        UUID translateFailJobId = createJob(token, videoId, "en", "kn");
        when(transcriptionProvider.transcribe(any(Path.class), anyString()))
                .thenReturn(new TranscriptionResult("en", List.of(new TranscriptSegmentData(1, 0.5, 2.5, "Hello."))));
        when(translationProvider.translateBatch(anyString(), anyString(), any(), any(), any()))
                .thenThrow(new ExternalProviderException("LLM request timed out", true));
        pipelineOrchestrator.executePipeline(translateFailJobId);

        JobStage translateStage = stageRepository.findByJobIdAndStageName(translateFailJobId, StageName.TRANSLATION).orElseThrow();
        assertThat(translateStage.getStatus()).isEqualTo(StageStatus.FAILED);
        assertThat(translateStage.getErrorMessage()).startsWith("[TRANSIENT_PROVIDER]");

        // 4. User cancels job mid-flight (during audio extraction) -> stops before transcription
        UUID cancelJobId = createJob(token, videoId, "en", "es");
        doAnswer(inv -> {
            mockMvc.perform(post("/api/v1/jobs/" + cancelJobId + "/cancel")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
            Path tempDir = Files.createTempDirectory("voxbridge-cancel-");
            Path chunk = Files.writeString(tempDir.resolve("chunk-0.wav"), "wav");
            return new AudioExtractionResult(5.0, "jobs/" + cancelJobId + "/audio/source.wav", tempDir,
                    List.of(new AudioChunk(0, 0.0, chunk, "jobs/" + cancelJobId + "/audio/chunks/chunk-000.wav")));
        }).when(audioExtractionService).extractAndChunk(any(), anyString(), anyString());
        pipelineOrchestrator.executePipeline(cancelJobId);

        ProcessingJob cancelled = jobRepository.findById(cancelJobId).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(JobStatus.CANCELLED);
        JobStage cancelledTranslate = stageRepository.findByJobIdAndStageName(cancelJobId, StageName.TRANSLATION).orElseThrow();
        assertThat(cancelledTranslate.getStatus()).isEqualTo(StageStatus.CANCELLED);
    }

    @Test
    void recoversInterruptedProcessingJobOnStartup() throws Exception {
        String token = registerAndGetToken("recovery@voxbridge.dev");
        UUID videoId = uploadSampleVideo(token);
        UUID jobId = createJob(token, videoId, "en", "hi");

        // Simulate app crash mid-TRANSCRIPTION
        ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
        job.setStatus(JobStatus.PROCESSING);
        job.setProgress(25);
        jobRepository.save(job);

        JobStage audioStage = stageRepository.findByJobIdAndStageName(jobId, StageName.AUDIO_EXTRACTION).orElseThrow();
        audioStage.setStatus(StageStatus.COMPLETED);
        stageRepository.save(audioStage);

        JobStage transcribeStage = stageRepository.findByJobIdAndStageName(jobId, StageName.TRANSCRIPTION).orElseThrow();
        transcribeStage.setStatus(StageStatus.IN_PROGRESS);
        stageRepository.save(transcribeStage);

        int recoveredCount = jobRecoveryService.recoverInterruptedJobs();

        assertThat(recoveredCount).isEqualTo(1);
        ProcessingJob recoveredJob = jobRepository.findById(jobId).orElseThrow();
        assertThat(recoveredJob.getStatus()).isEqualTo(JobStatus.QUEUED);
        assertThat(stageRepository.findByJobIdAndStageName(jobId, StageName.AUDIO_EXTRACTION).orElseThrow().getStatus())
                .isEqualTo(StageStatus.COMPLETED);
        assertThat(stageRepository.findByJobIdAndStageName(jobId, StageName.TRANSCRIPTION).orElseThrow().getStatus())
                .isEqualTo(StageStatus.PENDING);
        assertThat(eventRepository.findTop25ByJobIdOrderByCreatedAtDesc(jobId))
                .anyMatch(e -> "JOB_RECOVERED_ON_STARTUP".equals(e.getEventType()));
    }

    @Test
    void processesConcurrentJobsWithoutCrossContaminationAndRecordsMetrics() throws Exception {
        String token1 = registerAndGetToken("concurrent1@voxbridge.dev");
        String token2 = registerAndGetToken("concurrent2@voxbridge.dev");
        UUID video1 = uploadSampleVideo(token1);
        UUID video2 = uploadSampleVideo(token2);

        List<UUID> jobIds = List.of(
                createJob(token1, video1, "en", "hi"),
                createJob(token1, video1, "en", "te"),
                createJob(token2, video2, "en", "kn"),
                createJob(token2, video2, "en", "ta")
        );

        stubAudioSuccess();
        when(transcriptionProvider.transcribe(any(Path.class), anyString()))
                .thenReturn(new TranscriptionResult("en", List.of(
                        new TranscriptSegmentData(1, 0.5, 2.5, "Concurrent job test.")
                )));
        when(translationProvider.translateBatch(anyString(), anyString(), any(), any(), any()))
                .thenAnswer(inv -> {
                    String target = inv.getArgument(1);
                    return List.of(new TranslatedSegmentData(1, "Translated-" + target));
                });

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (UUID jobId : jobIds) {
                tasks.add(() -> {
                    pipelineOrchestrator.executePipeline(jobId);
                    return null;
                });
            }
            List<Future<Void>> futures = pool.invokeAll(tasks);
            for (Future<Void> future : futures) {
                future.get();
            }
        } finally {
            pool.shutdownNow();
        }

        for (UUID jobId : jobIds) {
            ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
            assertThat(job.getStatus()).isEqualTo(JobStatus.COMPLETED);
            assertThat(job.getProgress()).isEqualTo(100);
        }

        assertThat(subtitleService.getTranslation(UUID.fromString(
                userRepository.findByEmailIgnoreCase("concurrent1@voxbridge.dev").orElseThrow().getId().toString()
        ), jobIds.get(0)).get(0).translatedText()).isEqualTo("Translated-hi");

        assertThat(subtitleService.getTranslation(UUID.fromString(
                userRepository.findByEmailIgnoreCase("concurrent2@voxbridge.dev").orElseThrow().getId().toString()
        ), jobIds.get(2)).get(0).translatedText()).isEqualTo("Translated-kn");

        // Actuator metrics endpoint exposes recorded VoxBridge metrics
        mockMvc.perform(get("/actuator/metrics/voxbridge.jobs.completed")
                        .header("Authorization", "Bearer " + token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("voxbridge.jobs.completed"));

        assertThat(meterRegistry.find("voxbridge.stage.duration").timers()).isNotEmpty();
    }

    private void stubAudioSuccess() throws Exception {
        doAnswer(inv -> {
            UUID jobId = inv.getArgument(0);
            Path tempDir = Files.createTempDirectory("voxbridge-stub-");
            Path chunk = Files.writeString(tempDir.resolve("chunk-0.wav"), "wav");
            return new AudioExtractionResult(
                    10.0,
                    "jobs/" + jobId + "/audio/source.wav",
                    tempDir,
                    List.of(new AudioChunk(0, 0.0, chunk, "jobs/" + jobId + "/audio/chunks/chunk-000.wav"))
            );
        }).when(audioExtractionService).extractAndChunk(any(), anyString(), anyString());
    }

    private String registerAndGetToken(String email) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest("TestUser", email, "StrongPass123!"))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private UUID uploadSampleVideo(String token) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "sample.mp4", "video/mp4", "mp4".getBytes());
        MvcResult res = mockMvc.perform(multipart("/api/v1/videos/upload")
                        .file(file)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createJob(String token, UUID videoId, String src, String tgt) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/jobs")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateJobRequest(videoId, src, tgt))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }
}
