package com.voxbridge.transcription;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.common.ExternalProviderException;
import com.voxbridge.common.GroqAiProperties;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Whisper-compatible speech-to-text client backed by Groq's OpenAI-compatible audio endpoint.
 */
@Service
public class GroqWhisperClient implements TranscriptionProvider {

    private final RestClient restClient;
    private final GroqAiProperties properties;
    private final ObjectMapper objectMapper;

    public GroqWhisperClient(GroqAiProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(Math.max(5, properties.connectTimeoutSeconds())));
        requestFactory.setReadTimeout(Duration.ofSeconds(Math.max(10, properties.readTimeoutSeconds())));

        this.restClient = RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public TranscriptionResult transcribe(Path audioFile, String languageHint) {
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            throw new ExternalProviderException("GROQ_API_KEY is not configured", false);
        }

        MultipartBodyBuilder body = new MultipartBodyBuilder();
        body.part("file", new FileSystemResource(audioFile));
        body.part("model", properties.whisperModel());
        body.part("response_format", "verbose_json");
        body.part("temperature", "0");
        if (languageHint != null && !languageHint.isBlank() && !"auto".equalsIgnoreCase(languageHint)) {
            body.part("language", languageHint.toLowerCase(Locale.ROOT));
        }

        try {
            String rawResponse = restClient.post()
                    .uri("/audio/transcriptions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.apiKey())
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(body.build())
                    .retrieve()
                    .body(String.class);

            return normalizeResponse(rawResponse, languageHint);
        } catch (RestClientResponseException ex) {
            boolean retryable = ex.getStatusCode().value() == 429 || ex.getStatusCode().is5xxServerError();
            throw new ExternalProviderException(
                    "Groq Whisper API returned HTTP " + ex.getStatusCode().value() + ": " + ex.getResponseBodyAsString(),
                    ex,
                    retryable
            );
        } catch (ResourceAccessException ex) {
            throw new ExternalProviderException("Groq Whisper API request timed out or failed", ex, true);
        }
    }

    TranscriptionResult normalizeResponse(String rawJson, String fallbackLanguage) {
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            String detectedLanguage = root.path("language").asText("");
            if (detectedLanguage.isBlank()) {
                detectedLanguage = (fallbackLanguage != null && !"auto".equalsIgnoreCase(fallbackLanguage))
                        ? fallbackLanguage
                        : "en";
            } else {
                detectedLanguage = normalizeLanguageCode(detectedLanguage);
            }

            List<TranscriptSegmentData> segments = new ArrayList<>();
            JsonNode segmentsNode = root.path("segments");
            if (segmentsNode.isArray()) {
                int idx = 1;
                for (JsonNode node : segmentsNode) {
                    String text = node.path("text").asText("").trim();
                    if (text.isEmpty()) {
                        continue;
                    }
                    double start = Math.max(0.0, node.path("start").asDouble(0.0));
                    double end = node.path("end").asDouble(start + 1.0);
                    if (end <= start) {
                        end = start + 0.5;
                    }
                    segments.add(new TranscriptSegmentData(idx++, start, end, text));
                }
            }

            if (segments.isEmpty()) {
                String fullText = root.path("text").asText("").trim();
                if (!fullText.isEmpty()) {
                    double duration = Math.max(1.0, root.path("duration").asDouble(5.0));
                    segments.add(new TranscriptSegmentData(1, 0.0, duration, fullText));
                }
            }

            return new TranscriptionResult(detectedLanguage, segments);
        } catch (Exception ex) {
            throw new ExternalProviderException("Failed to parse Groq Whisper response", ex, false);
        }
    }

    private String normalizeLanguageCode(String raw) {
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "english" -> "en";
            case "hindi" -> "hi";
            case "telugu" -> "te";
            case "kannada" -> "kn";
            case "tamil" -> "ta";
            case "spanish" -> "es";
            case "french" -> "fr";
            case "german" -> "de";
            case "japanese" -> "ja";
            default -> lower.length() > 10 ? lower.substring(0, 10) : lower;
        };
    }
}
