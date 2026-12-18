package com.voxbridge.translation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.common.ExternalProviderException;
import com.voxbridge.common.GroqAiProperties;
import com.voxbridge.transcription.TranscriptSegmentData;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GroqLlmClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final GroqAiProperties props = new GroqAiProperties(
            "https://api.groq.com/openai/v1",
            "test-key",
            "whisper-large-v3-turbo",
            "llama-3.3-70b-versatile",
            15,
            10,
            30
    );

    @Test
    void llmParserValidatesStructuredJsonAndRejectsMissingSegment() {
        GroqLlmClient client = new GroqLlmClient(props, objectMapper);
        List<TranscriptSegmentData> batch = List.of(
                new TranscriptSegmentData(1, 0.5, 2.8, "Welcome."),
                new TranscriptSegmentData(2, 3.0, 5.0, "Goodbye.")
        );

        String validEnvelope = """
                {
                  "choices": [
                    {
                      "message": {
                        "content": "{\\"sourceLanguage\\":\\"en\\",\\"targetLanguage\\":\\"te\\",\\"segments\\":[{\\"segmentId\\":1,\\"translatedText\\":\\"స్వాగతం.\\"},{\\"segmentId\\":2,\\"translatedText\\":\\"వీడ్కోలు.\\"}]}"
                      }
                    }
                  ]
                }
                """;

        List<TranslatedSegmentData> parsed = client.parseAndValidateResponse(validEnvelope, batch);
        assertThat(parsed).hasSize(2);
        assertThat(parsed.get(0).translatedText()).isEqualTo("స్వాగతం.");

        String missingSegmentEnvelope = """
                {
                  "choices": [
                    {
                      "message": {
                        "content": "{\\"sourceLanguage\\":\\"en\\",\\"targetLanguage\\":\\"te\\",\\"segments\\":[{\\"segmentId\\":1,\\"translatedText\\":\\"స్వాగతం.\\"}]}"
                      }
                    }
                  ]
                }
                """;

        assertThatThrownBy(() -> client.parseAndValidateResponse(missingSegmentEnvelope, batch))
                .isInstanceOf(ExternalProviderException.class)
                .hasMessageContaining("missing segmentId=2");
    }
}
