package com.voxbridge.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.audio.AudioChunk;
import com.voxbridge.audio.AudioExtractionResult;
import com.voxbridge.audio.AudioExtractionService;
import com.voxbridge.auth.RegisterRequest;
import com.voxbridge.common.ExternalProviderException;
import com.voxbridge.job.CreateJobRequest;
import com.voxbridge.job.JobStatus;
import com.voxbridge.job.ProcessingJob;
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
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.kafka.listener.auto-startup=true",
        "voxbridge.kafka.enabled=true",
        "voxbridge.kafka.partitions=1",
        "voxbridge.kafka.replicas=1",
        "voxbridge.kafka.outbox-poll-ms=150",
        "voxbridge.kafka.max-retries=2",
        "voxbridge.kafka.initial-backoff-ms=100",
        "voxbridge.kafka.backoff-multiplier=1.5",
        "voxbridge.kafka.max-backoff-ms=300",
        "voxbridge.pipeline.auto-start-on-job-create=true",
        "voxbridge.pipeline.mode=kafka"
})
@EmbeddedKafka(partitions = 1, topics = {
        KafkaTopics.VIDEO_UPLOADED,
        KafkaTopics.AUDIO_EXTRACTED,
        KafkaTopics.TRANSCRIPTION_COMPLETED,
        KafkaTopics.TRANSLATION_COMPLETED,
        KafkaTopics.SUBTITLES_GENERATED,
        KafkaTopics.JOB_COMPLETED,
        KafkaTopics.JOB_FAILED,
        "transcription.completed.dlt"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext
class KafkaPipelineIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired
    private StorageService storageService;

    @Autowired
    private ProcessingJobRepository jobRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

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
        processedEventRepository.deleteAll();
        outboxEventRepository.deleteAll();
        subtitleFileRepository.deleteAll();
        jobRepository.deleteAll();
        videoFileRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void outboxAndKafkaTopicsDriveFullPipelineAndCleanupTempAudio() throws Exception {
        String token = registerAndGetToken("kafka1@voxbridge.dev");
        UUID videoId = uploadVideo(token);

        when(audioExtractionService.extractAndChunk(any(), anyString(), anyString()))
                .thenAnswer(inv -> {
                    UUID jobId = inv.getArgument(0);
                    String chunkKey = "jobs/" + jobId + "/audio/chunks/chunk-000.wav";
                    byte[] audioBytes = "wav-content".getBytes();
                    storageService.upload(chunkKey, new ByteArrayInputStream(audioBytes), audioBytes.length, "audio/wav");

                    Path tempDir = Files.createTempDirectory("voxbridge-kafka-test-");
                    Path localChunk = Files.writeString(tempDir.resolve("chunk-000.wav"), "wav-content");
                    return new AudioExtractionResult(
                            12.0,
                            "jobs/" + jobId + "/audio/source.wav",
                            tempDir,
                            List.of(new AudioChunk(0, 0.0, localChunk, chunkKey))
                    );
                });

        when(transcriptionProvider.transcribe(any(Path.class), anyString()))
                .thenReturn(new TranscriptionResult("en", List.of(
                        new TranscriptSegmentData(1, 0.5, 2.8, "Welcome to Kafka pipeline.")
                )));

        when(translationProvider.translateBatch(anyString(), anyString(), any(), any(), any()))
                .thenReturn(List.of(
                        new TranslatedSegmentData(1, "काफ्का पाइपलाइन में स्वागत है।")
                ));

        UUID jobId = createJob(token, videoId);

        Awaitility.await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
            assertThat(job.getStatus()).isEqualTo(JobStatus.COMPLETED);
            assertThat(job.getProgress()).isEqualTo(100);
        });

        // Outbox events all published, subtitles retained, temporary audio chunks cleaned up
        List<OutboxEvent> outboxEvents = outboxEventRepository.findAllByAggregateIdOrderByCreatedAtAsc(jobId);
        assertThat(outboxEvents).isNotEmpty();
        assertThat(outboxEvents).allMatch(e -> e.getStatus() == OutboxStatus.PUBLISHED);
        assertThat(storageService.exists("jobs/" + jobId + "/audio/chunks/chunk-000.wav")).isFalse();
        assertThat(storageService.exists("jobs/" + jobId + "/subtitles/output.srt")).isTrue();
        assertThat(storageService.exists("jobs/" + jobId + "/subtitles/output.vtt")).isTrue();
        verify(transcriptionProvider, times(1)).transcribe(any(Path.class), anyString());
    }

    @Test
    void permanentStageFailureRetriesAndRoutesToDeadLetterTopic() throws Exception {
        String token = registerAndGetToken("kafka2@voxbridge.dev");
        UUID videoId = uploadVideo(token);

        when(audioExtractionService.extractAndChunk(any(), anyString(), anyString()))
                .thenAnswer(inv -> {
                    UUID jobId = inv.getArgument(0);
                    String chunkKey = "jobs/" + jobId + "/audio/chunks/chunk-000.wav";
                    byte[] audioBytes = "wav-content".getBytes();
                    storageService.upload(chunkKey, new ByteArrayInputStream(audioBytes), audioBytes.length, "audio/wav");
                    Path tempDir = Files.createTempDirectory("voxbridge-kafka-dlt-");
                    Path localChunk = Files.writeString(tempDir.resolve("chunk-000.wav"), "wav-content");
                    return new AudioExtractionResult(
                            10.0,
                            "jobs/" + jobId + "/audio/source.wav",
                            tempDir,
                            List.of(new AudioChunk(0, 0.0, localChunk, chunkKey))
                    );
                });

        when(transcriptionProvider.transcribe(any(Path.class), anyString()))
                .thenReturn(new TranscriptionResult("en", List.of(
                        new TranscriptSegmentData(1, 0.5, 2.5, "Fail translation.")
                )));

        when(translationProvider.translateBatch(anyString(), anyString(), any(), any(), any()))
                .thenThrow(new ExternalProviderException("Simulated Groq outage", true));

        Map<String, Object> consumerProps = KafkaTestUtils.consumerProps("dlt-verifier-" + UUID.randomUUID(), "true", embeddedKafkaBroker);
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        Consumer<String, String> dltConsumer = new DefaultKafkaConsumerFactory<>(
                consumerProps, new StringDeserializer(), new StringDeserializer()
        ).createConsumer();
        embeddedKafkaBroker.consumeFromAnEmbeddedTopic(dltConsumer, KafkaTopics.dlt(KafkaTopics.TRANSCRIPTION_COMPLETED));

        UUID jobId = createJob(token, videoId);

        try {
            Awaitility.await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
                ProcessingJob job = jobRepository.findById(jobId).orElseThrow();
                assertThat(job.getStatus()).isEqualTo(JobStatus.FAILED);
            });

            // 1 initial attempt + 2 retries = 3 invocations
            verify(translationProvider, times(3)).translateBatch(anyString(), anyString(), any(), any(), any());

            ConsumerRecords<String, String> dltRecords = KafkaTestUtils.getRecords(dltConsumer, Duration.ofSeconds(5));
            assertThat(dltRecords.count()).isGreaterThanOrEqualTo(1);
        } finally {
            dltConsumer.close();
        }
    }

    private String registerAndGetToken(String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest("KafkaUser", email, "StrongPass123!"))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private UUID uploadVideo(String token) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "kafka.mp4", "video/mp4", "mp4".getBytes());
        MvcResult res = mockMvc.perform(multipart("/api/v1/videos/upload")
                        .file(file)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createJob(String token, UUID videoId) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/jobs")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateJobRequest(videoId, "en", "hi"))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }
}
