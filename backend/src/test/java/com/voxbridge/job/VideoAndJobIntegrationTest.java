package com.voxbridge.job;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.auth.RegisterRequest;
import com.voxbridge.storage.StorageService;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class VideoAndJobIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StorageService storageService;

    @Autowired
    private ProcessingJobRepository jobRepository;

    @Autowired
    private VideoFileRepository videoFileRepository;

    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void cleanDb() {
        jobRepository.deleteAll();
        videoFileRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void uploadVideoCreateJobTrackProgressAndCancelLifecycle() throws Exception {
        String token = registerAndGetToken("Alice", "alice@voxbridge.dev");

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "sample-talk.mp4",
                "video/mp4",
                "fake-mp4-binary-stream".getBytes()
        );

        MvcResult uploadResult = mockMvc.perform(multipart("/api/v1/videos/upload")
                        .file(file)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.originalFilename").value("sample-talk.mp4"))
                .andExpect(jsonPath("$.format").value("mp4"))
                .andReturn();

        JsonNode uploadJson = objectMapper.readTree(uploadResult.getResponse().getContentAsString());
        UUID videoId = UUID.fromString(uploadJson.get("id").asText());
        String storageKey = uploadJson.get("storageKey").asText();
        assertThat(storageService.exists(storageKey)).isTrue();

        CreateJobRequest createJobRequest = new CreateJobRequest(videoId, "en", "te");
        MvcResult jobResult = mockMvc.perform(post("/api/v1/jobs")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createJobRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.sourceLanguage").value("en"))
                .andExpect(jsonPath("$.targetLanguage").value("te"))
                .andExpect(jsonPath("$.stages.length()").value(5))
                .andExpect(jsonPath("$.stages[0].stageName").value("AUDIO_EXTRACTION"))
                .andReturn();

        UUID jobId = UUID.fromString(objectMapper.readTree(jobResult.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(get("/api/v1/jobs/" + jobId + "/progress")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentStage").value("AUDIO_EXTRACTION"))
                .andExpect(jsonPath("$.recentEvents[0].eventType").value("JOB_CREATED"));

        mockMvc.perform(post("/api/v1/jobs/" + jobId + "/cancel")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.stages[0].status").value("CANCELLED"));

        mockMvc.perform(post("/api/v1/jobs/" + jobId + "/cancel")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict());
    }

    @Test
    void enforcesStrictOwnershipAcrossUsersAndRejectsInvalidUploads() throws Exception {
        String ownerToken = registerAndGetToken("Owner", "owner@voxbridge.dev");
        String otherToken = registerAndGetToken("Other", "other@voxbridge.dev");

        MockMultipartFile invalidFile = new MockMultipartFile(
                "file",
                "malware.exe",
                "application/octet-stream",
                "bad".getBytes()
        );
        mockMvc.perform(multipart("/api/v1/videos/upload")
                        .file(invalidFile)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isBadRequest());

        MockMultipartFile validFile = new MockMultipartFile(
                "file",
                "lesson.mkv",
                "video/x-matroska",
                "mkv-content".getBytes()
        );
        MvcResult uploadResult = mockMvc.perform(multipart("/api/v1/videos/upload")
                        .file(validFile)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isCreated())
                .andReturn();

        UUID videoId = UUID.fromString(objectMapper.readTree(uploadResult.getResponse().getContentAsString()).get("id").asText());

        // Other user cannot inspect or create a job for owner's video
        mockMvc.perform(get("/api/v1/videos/" + videoId)
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/jobs")
                        .header("Authorization", "Bearer " + otherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateJobRequest(videoId, "en", "hi"))))
                .andExpect(status().isNotFound());

        // Owner creates job; other user cannot read, track progress, or cancel it
        MvcResult jobResult = mockMvc.perform(post("/api/v1/jobs")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateJobRequest(videoId, "en", "hi"))))
                .andExpect(status().isCreated())
                .andReturn();

        UUID jobId = UUID.fromString(objectMapper.readTree(jobResult.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(get("/api/v1/jobs")
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/api/v1/jobs/" + jobId)
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/jobs/" + jobId + "/progress")
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/jobs/" + jobId + "/cancel")
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isNotFound());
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
