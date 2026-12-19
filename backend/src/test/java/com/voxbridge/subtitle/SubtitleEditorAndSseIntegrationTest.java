package com.voxbridge.subtitle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.audio.AudioChunk;
import com.voxbridge.audio.AudioExtractionResult;
import com.voxbridge.audio.AudioExtractionService;
import com.voxbridge.auth.RegisterRequest;
import com.voxbridge.job.CreateJobRequest;
import com.voxbridge.job.ProcessingJobRepository;
import com.voxbridge.processing.PipelineOrchestrator;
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
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SubtitleEditorAndSseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PipelineOrchestrator pipelineOrchestrator;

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
    void supportsSseStreamSegmentEditingRegenerationAndAuthorizedVideoPreview() throws Exception {
        String ownerToken = registerAndGetToken("editor@voxbridge.dev");
        String otherToken = registerAndGetToken("stranger@voxbridge.dev");

        MockMultipartFile file = new MockMultipartFile("file", "editor.mp4", "video/mp4", "video-stream-bytes".getBytes());
        UUID videoId = UUID.fromString(objectMapper.readTree(
                mockMvc.perform(multipart("/api/v1/videos/upload")
                                .file(file)
                                .header("Authorization", "Bearer " + ownerToken))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString()
        ).get("id").asText());

        UUID jobId = UUID.fromString(objectMapper.readTree(
                mockMvc.perform(post("/api/v1/jobs")
                                .header("Authorization", "Bearer " + ownerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new CreateJobRequest(videoId, "en", "hi"))))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString()
        ).get("id").asText());

        Path tempDir = Files.createTempDirectory("voxbridge-editor-test-");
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
                        new TranscriptSegmentData(1, 0.5, 3.0, "Original speech.")
                )));
        when(translationProvider.translateBatch(anyString(), anyString(), any(), any(), any()))
                .thenReturn(List.of(new TranslatedSegmentData(1, "प्रारंभिक अनुवाद।")));

        pipelineOrchestrator.executePipeline(jobId);

        // SSE endpoint emits initial progress snapshot for completed job and rejects unauthorized user
        MvcResult sseResult = mockMvc.perform(get("/api/v1/jobs/" + jobId + "/events")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM))
                .andReturn();
        assertThat(sseResult.getResponse().getContentAsString()).contains("event:progress");
        assertThat(sseResult.getResponse().getContentAsString()).contains("COMPLETED");

        mockMvc.perform(get("/api/v1/jobs/" + jobId + "/events")
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isNotFound());

        // Authorized video preview stream
        MvcResult videoStream = mockMvc.perform(get("/api/v1/jobs/" + jobId + "/video")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(videoStream.getResponse().getContentAsString()).isEqualTo("video-stream-bytes");

        mockMvc.perform(get("/api/v1/jobs/" + jobId + "/video")
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isNotFound());

        // Edit translated segment & regenerate subtitles
        JsonNode segments = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/jobs/" + jobId + "/translation")
                                .header("Authorization", "Bearer " + ownerToken))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString()
        );
        UUID segmentId = UUID.fromString(segments.get(0).get("transcriptSegmentId").asText());

        mockMvc.perform(patch("/api/v1/jobs/" + jobId + "/segments/" + segmentId)
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateSegmentRequest("Edited subtitle line"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.translatedText").value("Edited subtitle line"));

        JsonNode regenFiles = objectMapper.readTree(
                mockMvc.perform(post("/api/v1/jobs/" + jobId + "/subtitles/regenerate")
                                .header("Authorization", "Bearer " + ownerToken))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.length()").value(2))
                        .andReturn().getResponse().getContentAsString()
        );

        String srtFileId = regenFiles.get(0).get("id").asText();
        MvcResult srtDownload = mockMvc.perform(get("/api/v1/jobs/" + jobId + "/download/" + srtFileId)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(srtDownload.getResponse().getContentAsString()).contains("Edited subtitle line");
    }

    private String registerAndGetToken(String email) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest("EditorUser", email, "StrongPass123!"))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }
}
