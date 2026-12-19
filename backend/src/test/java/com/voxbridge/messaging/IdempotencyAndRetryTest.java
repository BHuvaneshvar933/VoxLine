package com.voxbridge.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.auth.RegisterRequest;
import com.voxbridge.job.CreateJobRequest;
import com.voxbridge.job.JobStage;
import com.voxbridge.job.JobStageRepository;
import com.voxbridge.job.JobStatus;
import com.voxbridge.job.ProcessingJob;
import com.voxbridge.job.ProcessingJobRepository;
import com.voxbridge.job.StageName;
import com.voxbridge.job.StageStatus;
import com.voxbridge.processing.PipelineStageHandlers;
import com.voxbridge.user.UserRepository;
import com.voxbridge.video.VideoFileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IdempotencyAndRetryTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private IdempotencyService idempotencyService;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private ProcessingJobRepository jobRepository;

    @Autowired
    private JobStageRepository stageRepository;

    @Autowired
    private VideoFileRepository videoFileRepository;

    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void cleanDb() {
        processedEventRepository.deleteAll();
        jobRepository.deleteAll();
        videoFileRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void consumerSkipsDuplicateEventIds() {
        PipelineStageHandlers handlers = Mockito.mock(PipelineStageHandlers.class);
        PipelineKafkaConsumers consumers = new PipelineKafkaConsumers(objectMapper, idempotencyService, handlers);

        PipelineEvent event = PipelineEvent.videoUploaded(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        String json;
        try {
            json = objectMapper.writeValueAsString(event);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }

        AtomicInteger calls = new AtomicInteger();
        consumers.consumeIdempotently(KafkaTopics.VIDEO_UPLOADED, json, e -> calls.incrementAndGet());
        consumers.consumeIdempotently(KafkaTopics.VIDEO_UPLOADED, json, e -> calls.incrementAndGet());

        assertThat(calls.get()).isEqualTo(1);
        assertThat(idempotencyService.isAlreadyProcessed(event.eventId(), "voxbridge-workers")).isTrue();
    }

    @Test
    void retryResumesFromFailedStageWithoutResettingCompletedStages() throws Exception {
        MvcResult regResult = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest("ResumeUser", "resume@voxbridge.dev", "StrongPass123!"))))
                .andExpect(status().isCreated())
                .andReturn();
        String token = objectMapper.readTree(regResult.getResponse().getContentAsString()).get("accessToken").asText();

        MockMultipartFile file = new MockMultipartFile("file", "clip.mp4", "video/mp4", "video".getBytes());
        UUID videoId = UUID.fromString(objectMapper.readTree(
                mockMvc.perform(multipart("/api/v1/videos/upload")
                                .file(file)
                                .header("Authorization", "Bearer " + token))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString()
        ).get("id").asText());

        UUID jobId = UUID.fromString(objectMapper.readTree(
                mockMvc.perform(post("/api/v1/jobs")
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new CreateJobRequest(videoId, "en", "hi"))))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString()
        ).get("id").asText());

        // Simulate AUDIO_EXTRACTION & TRANSCRIPTION succeeded, TRANSLATION failed
        ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
        job.setStatus(JobStatus.FAILED);
        job.setProgress(50);
        jobRepository.save(job);

        for (JobStage stage : stageRepository.findAllByJobId(jobId)) {
            if (stage.getStageName() == StageName.AUDIO_EXTRACTION || stage.getStageName() == StageName.TRANSCRIPTION) {
                stage.setStatus(StageStatus.COMPLETED);
            } else if (stage.getStageName() == StageName.TRANSLATION) {
                stage.setStatus(StageStatus.FAILED);
                stage.setErrorMessage("LLM timeout");
            }
            stageRepository.save(stage);
        }

        mockMvc.perform(post("/api/v1/jobs/" + jobId + "/retry")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.progress").value(50))
                .andExpect(jsonPath("$.stages[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.stages[1].status").value("COMPLETED"))
                .andExpect(jsonPath("$.stages[2].status").value("PENDING"))
                .andExpect(jsonPath("$.stages[2].errorMessage").doesNotExist());
    }
}
