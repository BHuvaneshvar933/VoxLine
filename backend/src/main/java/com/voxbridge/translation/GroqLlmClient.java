package com.voxbridge.translation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.common.ExternalProviderException;
import com.voxbridge.common.GroqAiProperties;
import com.voxbridge.transcription.TranscriptSegmentData;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Context-aware subtitle translator backed by Groq's OpenAI-compatible chat completions API.
 */
@Service
public class GroqLlmClient implements TranslationProvider {

    private final RestClient restClient;
    private final GroqAiProperties properties;
    private final ObjectMapper objectMapper;

    public GroqLlmClient(GroqAiProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(Math.max(5, properties.connectTimeoutSeconds())));
        requestFactory.setReadTimeout(Duration.ofSeconds(Math.max(15, properties.readTimeoutSeconds())));

        this.restClient = RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public List<TranslatedSegmentData> translateBatch(
            String sourceLanguage,
            String targetLanguage,
            List<TranscriptSegmentData> batch,
            List<TranscriptSegmentData> precedingContext,
            Map<String, String> glossary
    ) {
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            throw new ExternalProviderException("GROQ_API_KEY is not configured", false);
        }

        try {
            String userPrompt = buildUserPrompt(sourceLanguage, targetLanguage, batch, precedingContext, glossary);
            Map<String, Object> payload = Map.of(
                    "model", properties.llmModel(),
                    "temperature", 0.2,
                    "response_format", Map.of("type", "json_object"),
                    "messages", List.of(
                            Map.of("role", "system", "content", buildSystemPrompt(sourceLanguage, targetLanguage)),
                            Map.of("role", "user", "content", userPrompt)
                    )
            );

            String rawResponse = restClient.post()
                    .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(String.class);

            return parseAndValidateResponse(rawResponse, batch);
        } catch (ExternalProviderException ex) {
            throw ex;
        } catch (RestClientResponseException ex) {
            boolean retryable = ex.getStatusCode().value() == 429 || ex.getStatusCode().is5xxServerError();
            throw new ExternalProviderException(
                    "Groq LLM API returned HTTP " + ex.getStatusCode().value() + ": " + ex.getResponseBodyAsString(),
                    ex,
                    retryable
            );
        } catch (ResourceAccessException ex) {
            throw new ExternalProviderException("Groq LLM API request timed out or failed", ex, true);
        } catch (Exception ex) {
            throw new ExternalProviderException("Failed to call Groq LLM translation API", ex, false);
        }
    }

    List<TranslatedSegmentData> parseAndValidateResponse(String rawCompletionResponse, List<TranscriptSegmentData> expectedBatch) {
        try {
            JsonNode envelope = objectMapper.readTree(rawCompletionResponse);
            String content = envelope.path("choices").path(0).path("message").path("content").asText("");
            if (content.isBlank()) {
                throw new ExternalProviderException("Groq LLM returned empty message content", true);
            }
            return parseAndValidateTranslationJson(content, expectedBatch);
        } catch (ExternalProviderException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ExternalProviderException("Invalid Groq LLM response envelope", ex, true);
        }
    }

    List<TranslatedSegmentData> parseAndValidateTranslationJson(String jsonContent, List<TranscriptSegmentData> expectedBatch) {
        try {
            JsonNode root = objectMapper.readTree(jsonContent);
            JsonNode segmentsNode = root.path("segments");
            if (!segmentsNode.isArray()) {
                throw new ExternalProviderException("LLM JSON response missing 'segments' array", true);
            }

            Map<Integer, String> byId = new LinkedHashMap<>();
            for (JsonNode item : segmentsNode) {
                if (!item.has("segmentId")) {
                    continue;
                }
                int id = item.get("segmentId").asInt(-1);
                String text = item.path("translatedText").asText("").trim();
                if (id >= 0 && !text.isEmpty()) {
                    byId.put(id, text);
                }
            }

            List<TranslatedSegmentData> validated = new ArrayList<>(expectedBatch.size());
            for (TranscriptSegmentData expected : expectedBatch) {
                String translated = byId.get(expected.index());
                if (translated == null || translated.isBlank()) {
                    throw new ExternalProviderException(
                            "LLM translation output missing segmentId=" + expected.index(),
                            true
                    );
                }
                validated.add(new TranslatedSegmentData(expected.index(), translated));
            }
            return validated;
        } catch (ExternalProviderException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ExternalProviderException("LLM output is not valid JSON: " + ex.getMessage(), ex, true);
        }
    }

    private String buildSystemPrompt(String sourceLanguage, String targetLanguage) {
        return """
                You are a professional subtitle translator translating spoken video transcripts from %s to %s.
                Rules:
                1. Preserve the natural meaning, tone, and speaker intent using surrounding context.
                2. Keep translations concise and readable for on-screen subtitles without losing information.
                3. Preserve proper nouns, brand names, acronyms, and technical terms consistently.
                4. If a glossary is provided, strictly apply the glossary translations.
                5. Translate ONLY the items in "segments_to_translate". Do NOT merge, split, skip, or reorder segment IDs.
                6. Respond strictly with valid JSON matching:
                   {"sourceLanguage":"%s","targetLanguage":"%s","segments":[{"segmentId":1,"translatedText":"..."}]}
                """.formatted(sourceLanguage, targetLanguage, sourceLanguage, targetLanguage);
    }

    private String buildUserPrompt(
            String sourceLanguage,
            String targetLanguage,
            List<TranscriptSegmentData> batch,
            List<TranscriptSegmentData> precedingContext,
            Map<String, String> glossary
    ) throws Exception {
        Map<String, Object> promptBody = new LinkedHashMap<>();
        promptBody.put("sourceLanguage", sourceLanguage);
        promptBody.put("targetLanguage", targetLanguage);
        if (glossary != null && !glossary.isEmpty()) {
            promptBody.put("glossary", glossary);
        }
        if (precedingContext != null && !precedingContext.isEmpty()) {
            promptBody.put("preceding_context_do_not_translate", precedingContext.stream()
                    .map(s -> Map.of("segmentId", s.index(), "text", s.text()))
                    .toList());
        }
        promptBody.put("segments_to_translate", batch.stream()
                .map(s -> Map.of(
                        "segmentId", s.index(),
                        "start", s.startSeconds(),
                        "end", s.endSeconds(),
                        "text", s.text()
                ))
                .toList());
        return objectMapper.writeValueAsString(promptBody);
    }
}
