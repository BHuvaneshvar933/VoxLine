package com.voxbridge.processing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.audio.AudioChunk;
import com.voxbridge.audio.AudioExtractionResult;
import com.voxbridge.audio.AudioExtractionService;
import com.voxbridge.auth.RegisterRequest;
import com.voxbridge.job.CreateJobRequest;
import com.voxbridge.job.JobStatus;
import com.voxbridge.job.ProcessingJobRepository;
import com.voxbridge.storage.StorageService;
import com.voxbridge.subtitle.SubtitleFileRepository;
import com.voxbridge.transcription.TranscriptSegmentData;
import com.voxbridge.transcription.TranscriptionProvider;
import com.voxbridge.transcription.TranscriptionResult;
import com.voxbridge.translation.TranslatedSegmentData;
import com.voxbridge.translation.TranslationProvider;
import com.voxbridge.user.UserRepository;
import com.voxbridge.video.VideoFileRepository;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PipelineEndToEndIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PipelineOrchestrator pipelineOrchestrator;

    @Autowired
    private StorageService storageService;

    @Autowired
    private ProcessingJobRepository jobRepository;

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
        jobRepository.deleteAll();
        videoFileRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void fullPipelineProducesShiftedTranscriptTranslationAndDownloadableSrtVtt() throws Exception {
        String ownerToken = registerAndGetToken("Creator", "creator@voxbridge.dev");
        String intruderToken = registerAndGetToken("Intruder", "intruder@voxbridge.dev");

        MockMultipartFile videoFile = new MockMultipartFile(
                "file", "demo.mp4", "video/mp4", "mp4-stream".getBytes()
        );
        MvcResult uploadResult = mockMvc.perform(multipart("/api/v1/videos/upload")
                        .file(videoFile)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isCreated())
                .andReturn();
        UUID videoId = UUID.fromString(objectMapper.readTree(uploadResult.getResponse().getContentAsString()).get("id").asText());

        MvcResult jobResult = mockMvc.perform(post("/api/v1/jobs")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateJobRequest(videoId, "auto", "hi", Map.of("VoxBridge", "VoxBridge"))
                        )))
                .andExpect(status().isCreated())
                .andReturn();
        UUID jobId = UUID.fromString(objectMapper.readTree(jobResult.getResponse().getContentAsString()).get("id").asText());

        Path tempDir = Files.createTempDirectory("voxbridge-e2e-");
        Path chunk0 = Files.writeString(tempDir.resolve("chunk-0.wav"), "wav0");
        Path chunk1 = Files.writeString(tempDir.resolve("chunk-1.wav"), "wav1");

        when(audioExtractionService.extractAndChunk(any(), anyString(), anyString()))
                .thenReturn(new AudioExtractionResult(
                        135.0,
                        "jobs/" + jobId + "/audio/source.wav",
                        tempDir,
                        List.of(
                                new AudioChunk(0, 0.0, chunk0, "jobs/" + jobId + "/audio/chunks/chunk-000.wav"),
                                new AudioChunk(1, 120.0, chunk1, "jobs/" + jobId + "/audio/chunks/chunk-001.wav")
                        )
                ));

        when(transcriptionProvider.transcribe(chunk0, "auto"))
                .thenReturn(new TranscriptionResult("en", List.of(
                        new TranscriptSegmentData(1, 0.5, 2.8, "Welcome to VoxBridge.")
                )));
        when(transcriptionProvider.transcribe(chunk1, "auto"))
                .thenReturn(new TranscriptionResult("en", List.of(
                        new TranscriptSegmentData(1, 1.0, 3.5, "Chunk offset works.")
                )));

        when(translationProvider.translateBatch(anyString(), anyString(), any(), any(), any()))
                .thenReturn(List.of(
                        new TranslatedSegmentData(1, "VoxBridge में आपका स्वागत है।"),
                        new TranslatedSegmentData(2, "चंक ऑफसेट काम करता है।")
                ));

        pipelineOrchestrator.executePipeline(jobId);

        mockMvc.perform(get("/api/v1/jobs/" + jobId)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.progress").value(100))
                .andExpect(jsonPath("$.sourceLanguage").value("en"))
                .andExpect(jsonPath("$.videoDuration").value(135.0));

        // Verify chunk 2 timestamp shifted by +120s -> 121.0
        mockMvc.perform(get("/api/v1/jobs/" + jobId + "/transcript")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].startTime").value(121.0))
                .andExpect(jsonPath("$[1].endTime").value(123.5));

        mockMvc.perform(get("/api/v1/jobs/" + jobId + "/translation")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].translatedText").value("VoxBridge में आपका स्वागत है।"));

        MvcResult subsResult = mockMvc.perform(get("/api/v1/jobs/" + jobId + "/subtitles")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andReturn();

        JsonNode subsJson = objectMapper.readTree(subsResult.getResponse().getContentAsString());
        String srtFileId = subsJson.get(0).get("id").asText();
        String vttFileId = subsJson.get(1).get("id").asText();

        MvcResult srtDownload = mockMvc.perform(get("/api/v1/jobs/" + jobId + "/download/" + srtFileId)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString(".srt")))
                .andReturn();
        assertThat(srtDownload.getResponse().getContentAsString()).contains("00:02:01,000 --> 00:02:03,500");

        MvcResult vttDownload = mockMvc.perform(get("/api/v1/jobs/" + jobId + "/download/" + vttFileId)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(vttDownload.getResponse().getContentAsString()).startsWith("WEBVTT");

        assertThat(storageService.exists("jobs/" + jobId + "/transcripts/original.json")).isTrue();
        assertThat(storageService.exists("jobs/" + jobId + "/translations/translated.json")).isTrue();

        // Ownership enforcement on transcript, subtitles, and download
        mockMvc.perform(get("/api/v1/jobs/" + jobId + "/transcript")
                        .header("Authorization", "Bearer " + intruderToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/jobs/" + jobId + "/download/" + srtFileId)
                        .header("Authorization", "Bearer " + intruderToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void failedPipelineCanBeRetried() throws Exception {
        String token = registerAndGetToken("RetryUser", "retry@voxbridge.dev");

        MockMultipartFile videoFile = new MockMultipartFile(
                "file", "retry.mp4", "video/mp4", "mp4-stream".getBytes()
        );
        UUID videoId = UUID.fromString(objectMapper.readTree(
                mockMvc.perform(multipart("/api/v1/videos/upload")
                                .file(videoFile)
                                .header("Authorization", "Bearer " + token))
                        .andReturn().getResponse().getContentAsString()
        ).get("id").asText());

        UUID jobId = UUID.fromString(objectMapper.readTree(
                mockMvc.perform(post("/api/v1/jobs")
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new CreateJobRequest(videoId, "en", "te"))))
                        .andReturn().getResponse().getContentAsString()
        ).get("id").asText());

        when(audioExtractionService.extractAndChunk(any(), anyString(), anyString()))
                .thenThrow(new RuntimeException("FFmpeg not found"));

        pipelineOrchestrator.executePipeline(jobId);

        assertThat(jobRepository.findById(jobId).orElseThrow().getStatus()).isEqualTo(JobStatus.FAILED);

        mockMvc.perform(post("/api/v1/jobs/" + jobId + "/retry")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("QUEUED"));
    }

    private String registerAndGetToken(String name, String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest(name, email, "StrongPass123!"))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
    }
}
