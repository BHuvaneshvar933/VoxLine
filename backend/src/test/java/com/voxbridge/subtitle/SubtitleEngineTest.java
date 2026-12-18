package com.voxbridge.subtitle;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SubtitleEngineTest {

    private SubtitleEngine engine;
    private SubtitleFormatter formatter;

    @BeforeEach
    void setUp() {
        SubtitleProperties props = new SubtitleProperties(2, 42, 1.0, 7.0, 20.0, 0.05);
        engine = new SubtitleEngine(props);
        formatter = new SubtitleFormatter();
    }

    @Test
    void splitsLongTranslationAtSentenceBoundariesAndPreservesAllText() {
        UUID segId = UUID.randomUUID();
        String longText = "Welcome to VoxBridge. Today we will explore distributed video processing and reliable AI subtitle generation across multiple languages.";

        SubtitleEngine.EngineOutput output = engine.generateCues(List.of(
                new SubtitleSegmentInput(segId, 1, 0.5, 9.5, longText)
        ));

        assertThat(output.cues().size()).isGreaterThan(1);
        for (SubtitleCue cue : output.cues()) {
            assertThat(cue.lines().size()).isLessThanOrEqualTo(2);
            for (String line : cue.lines()) {
                assertThat(line.length()).isLessThanOrEqualTo(42);
            }
        }

        String reconstructed = output.cues().stream()
                .map(c -> String.join(" ", c.lines()))
                .reduce((a, b) -> a + " " + b)
                .orElse("");
        assertThat(reconstructed).isEqualTo(longText);
    }

    @Test
    void enforcesNonOverlappingChronologicalTimestamps() {
        List<SubtitleSegmentInput> inputs = List.of(
                new SubtitleSegmentInput(UUID.randomUUID(), 2, 2.0, 4.0, "Second line."),
                new SubtitleSegmentInput(UUID.randomUUID(), 1, 0.5, 2.5, "First line.")
        );

        List<SubtitleCue> cues = engine.generateCues(inputs).cues();

        assertThat(cues).hasSize(2);
        assertThat(cues.get(0).joinedText()).isEqualTo("First line.");
        assertThat(cues.get(1).joinedText()).isEqualTo("Second line.");
        assertThat(cues.get(0).endTime()).isLessThanOrEqualTo(cues.get(1).startTime());
    }

    @Test
    void flagsFastOrCompressedTimingForReviewInsteadOfDroppingContent() {
        UUID fastSegId = UUID.randomUUID();
        List<SubtitleSegmentInput> inputs = List.of(
                new SubtitleSegmentInput(fastSegId, 1, 0.0, 0.8, "This is way too much text to read comfortably inside less than one second."),
                new SubtitleSegmentInput(UUID.randomUUID(), 2, 0.85, 3.0, "Normal pace.")
        );

        SubtitleEngine.EngineOutput output = engine.generateCues(inputs);

        assertThat(output.flaggedTranscriptSegmentIds()).contains(fastSegId);
        assertThat(output.cues().stream().anyMatch(SubtitleCue::needsReview)).isTrue();
    }

    @Test
    void formatsValidSrtAndVttOutputs() {
        List<SubtitleCue> cues = List.of(
                new SubtitleCue(1, UUID.randomUUID(), 0.5, 2.8, List.of("Welcome to our channel."), false),
                new SubtitleCue(2, UUID.randomUUID(), 3.0, 5.4, List.of("Today we learn AI.", "Let us begin."), false)
        );

        String srt = formatter.toSrt(cues);
        String vtt = formatter.toVtt(cues);

        assertThat(srt).contains("1\n00:00:00,500 --> 00:00:02,800\nWelcome to our channel.");
        assertThat(srt).contains("2\n00:00:03,000 --> 00:00:05,400\nToday we learn AI.\nLet us begin.");
        assertThat(vtt).startsWith("WEBVTT\n\n");
        assertThat(vtt).contains("00:00:00.500 --> 00:00:02.800\nWelcome to our channel.");
    }
}
