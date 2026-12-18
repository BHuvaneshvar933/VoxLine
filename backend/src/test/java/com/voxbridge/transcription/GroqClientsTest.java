package com.voxbridge.transcription;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.common.GroqAiProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GroqClientsTest {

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
    void whisperNormalizerExtractsLanguageAndClampsTimestamps() {
        GroqWhisperClient client = new GroqWhisperClient(props, objectMapper);
        String raw = """
                {
                  "language": "English",
                  "segments": [
                    {"start": 0.5, "end": 2.8, "text": " Welcome to our channel. "},
                    {"start": 3.0, "end": 2.0, "text": "Clamped end."},
                    {"start": 4.0, "end": 5.0, "text": "   "}
                  ]
                }
                """;

        TranscriptionResult result = client.normalizeResponse(raw, "auto");

        assertThat(result.detectedLanguage()).isEqualTo("en");
        assertThat(result.segments()).hasSize(2);
        assertThat(result.segments().get(0).text()).isEqualTo("Welcome to our channel.");
        assertThat(result.segments().get(1).endSeconds()).isEqualTo(3.5);
    }
}
