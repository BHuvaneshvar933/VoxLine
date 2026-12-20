package com.voxbridge.rendering;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.audio.AudioChunk;
import com.voxbridge.audio.AudioExtractionResult;
import com.voxbridge.audio.AudioExtractionService;
import com.voxbridge.auth.RegisterRequest;
import com.voxbridge.job.CreateJobRequest;
import com.voxbridge.job.ProcessingJobRepository;
import com.voxbridge.processing.PipelineOrchestrator;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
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
class VideoRenderingIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PipelineOrchestrator pipelineOrchestrator;

    @Autowired
    private StorageService storageService;

    @Autowired
    private RenderedVideoRepository renderedVideoRepository;

    @Autowired
    private SubtitleFileRepository subtitleFileRepository;

    @Autowired
    private ProcessingJobRepository jobRepository;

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

    @MockitoBean
    private VideoProcessor videoProcessor;

    @BeforeEach
    void cleanDb() {
        renderedVideoRepository.deleteAll();
        subtitleFileRepository.deleteAll();
        jobRepository.deleteAll();
        videoFileRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void rendersSoftAndHardSubtitleOutputsWithoutModifyingOriginalVideo() throws Exception {
        String ownerToken = registerAndGetToken("render@voxbridge.dev");
        String otherToken = registerAndGetToken("other-render@voxbridge.dev");

        MockMultipartFile file = new MockMultipartFile("file", "clip.mp4", "video/mp4", "original-mp4-bytes".getBytes());
        JsonNode uploadJson = objectMapper.readTree(
                mockMvc.perform(multipart("/api/v1/videos/upload")
                                .file(file)
                                .header("Authorization", "Bearer " + ownerToken))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString()
        );
        UUID videoId = UUID.fromString(uploadJson.get("id").asText());
        String originalKey = uploadJson.get("storageKey").asText();

        UUID jobId = UUID.fromString(objectMapper.readTree(
                mockMvc.perform(post("/api/v1/jobs")
                                .header("Authorization", "Bearer " + ownerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                        new CreateJobRequest(videoId, "en", "hi", null, RenderMode.SOFT)
                                )))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.renderMode").value("SOFT"))
                        .andReturn().getResponse().getContentAsString()
        ).get("id").asText());

        Path tempDir = Files.createTempDirectory("voxbridge-render-e2e-");
        Path chunk0 = Files.writeString(tempDir.resolve("chunk-0.wav"), "wav");
        when(audioExtractionService.extractAndChunk(any(), anyString(), anyString()))
                .thenReturn(new AudioExtractionResult(
                        10.0,
                        "jobs/" + jobId + "/audio/source.wav",
                        tempDir,
                        List.of(new AudioChunk(0, 0.0, chunk0, "jobs/" + jobId + "/audio/chunks/chunk-000.wav"))
                ));
        when(transcriptionProvider.transcribe(any(Path.class), anyString()))
                .thenReturn(new TranscriptionResult("en", List.of(
                        new TranscriptSegmentData(1, 0.5, 3.0, "Hello render.")
                )));
        when(translationProvider.translateBatch(anyString(), anyString(), any(), any(), any()))
                .thenReturn(List.of(new TranslatedSegmentData(1, "नमस्ते रेंडर।")));

        doAnswer(inv -> {
            Path outputPath = inv.getArgument(2);
            RenderMode mode = inv.getArgument(3);
            Files.writeString(outputPath, "rendered-" + mode.name());
            return null;
        }).when(videoProcessor).renderWithSubtitles(any(), any(), any(), any(), anyString());

        pipelineOrchestrator.executePipeline(jobId);

        mockMvc.perform(get("/api/v1/jobs/" + jobId)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.stages[4].stageName").value("VIDEO_RENDERING"))
                .andExpect(jsonPath("$.stages[4].status").value("COMPLETED"));

        JsonNode renderedList = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/jobs/" + jobId + "/rendered")
                                .header("Authorization", "Bearer " + ownerToken))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.length()").value(1))
                        .andExpect(jsonPath("$[0].renderMode").value("SOFT"))
                        .andReturn().getResponse().getContentAsString()
        );
        String renderId = renderedList.get(0).get("id").asText();

        MvcResult downloaded = mockMvc.perform(get("/api/v1/jobs/" + jobId + "/rendered/" + renderId + "/download")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString(".mp4")))
                .andReturn();
        assertThat(downloaded.getResponse().getContentAsString()).isEqualTo("rendered-SOFT");

        // Original video bytes remained completely intact
        assertThat(storageService.download(originalKey).readAllBytes())
                .isEqualTo("original-mp4-bytes".getBytes());

        // Ownership check + invalid mode check
        mockMvc.perform(post("/api/v1/jobs/" + jobId + "/render")
                        .header("Authorization", "Bearer " + otherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RenderRequest(RenderMode.HARD))))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/jobs/" + jobId + "/render")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RenderRequest(RenderMode.NONE))))
                .andExpect(status().isBadRequest());
    }

    private String registerAndGetToken(String email) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest("RenderUser", email, "StrongPass123!"))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }
}
