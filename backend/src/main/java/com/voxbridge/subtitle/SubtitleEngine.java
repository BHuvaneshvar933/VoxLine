package com.voxbridge.subtitle;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic Java subtitle segmentation and timing engine.
 * Enforces line/character limits, sentence-aware splitting, chronological non-overlapping intervals,
 * readable display speeds, and review flagging without discarding content.
 */
@Service
public class SubtitleEngine {

    private static final Pattern SENTENCE_END_PATTERN = Pattern.compile("[^.!?।\\n]+(?:[.!?।]+|$)");

    private final SubtitleProperties properties;

    public SubtitleEngine(SubtitleProperties properties) {
        this.properties = properties;
    }

    public EngineOutput generateCues(List<SubtitleSegmentInput> inputs) {
        if (inputs == null || inputs.isEmpty()) {
            return new EngineOutput(List.of(), Set.of());
        }

        int maxLines = Math.max(1, properties.maxLinesPerCue());
        int maxCharsPerLine = Math.max(10, properties.maxCharsPerLine());
        int maxCharsPerCue = maxLines * maxCharsPerLine;
        double minDuration = Math.max(0.2, properties.minDurationSeconds());
        double maxDuration = Math.max(minDuration, properties.maxDurationSeconds());
        double maxCps = Math.max(5.0, properties.maxCharsPerSecond());
        double minGap = Math.max(0.0, properties.minGapSeconds());

        List<SubtitleSegmentInput> ordered = inputs.stream()
                .sorted(Comparator.comparingInt(SubtitleSegmentInput::segmentIndex)
                        .thenComparingDouble(SubtitleSegmentInput::startTime))
                .toList();

        List<SubtitleCue> cues = new ArrayList<>();
        Set<UUID> flaggedSegments = new LinkedHashSet<>();
        double lastCueEnd = 0.0;
        int cueIndex = 1;

        for (int i = 0; i < ordered.size(); i++) {
            SubtitleSegmentInput segment = ordered.get(i);
            String normalizedText = normalizeWhitespace(segment.translatedText());
            if (normalizedText.isEmpty()) {
                continue;
            }

            double segStart = Math.max(lastCueEnd > 0 ? lastCueEnd + minGap : 0.0, Math.max(0.0, segment.startTime()));
            double nextSegStart = (i + 1 < ordered.size())
                    ? Math.max(segStart + 0.1, ordered.get(i + 1).startTime())
                    : Double.MAX_VALUE;
            double segEnd = Math.max(segStart + 0.1, segment.endTime());

            // Clamp against next segment start so cues never overlap
            if (nextSegStart < Double.MAX_VALUE) {
                segEnd = Math.min(segEnd, Math.max(segStart + 0.1, nextSegStart - minGap));
            }

            List<String> chunkTexts = splitIntoCueChunks(normalizedText, maxCharsPerCue);
            double totalWindow = Math.max(0.1, segEnd - segStart);

            // Extend slightly into idle gap if single/split cues would otherwise violate minDuration, without overlapping next segment
            double desiredMinWindow = chunkTexts.size() * minDuration;
            if (totalWindow < desiredMinWindow && nextSegStart < Double.MAX_VALUE) {
                double maxAllowedEnd = Math.max(segEnd, nextSegStart - minGap);
                segEnd = Math.min(maxAllowedEnd, segStart + desiredMinWindow);
                totalWindow = Math.max(0.1, segEnd - segStart);
            } else if (totalWindow < desiredMinWindow && nextSegStart == Double.MAX_VALUE) {
                segEnd = segStart + desiredMinWindow;
                totalWindow = desiredMinWindow;
            }

            int totalChars = Math.max(1, chunkTexts.stream().mapToInt(String::length).sum());
            double cursor = segStart;

            for (int c = 0; c < chunkTexts.size(); c++) {
                String cueText = chunkTexts.get(c);
                double proportion = (double) cueText.length() / totalChars;
                double rawDuration = (c == chunkTexts.size() - 1)
                        ? (segEnd - cursor)
                        : (totalWindow * proportion);
                double cueStart = roundMillis(cursor);
                double cueEnd = roundMillis(Math.max(cueStart + 0.05, cursor + rawDuration));

                if (cueEnd - cueStart > maxDuration && chunkTexts.size() == 1) {
                    cueEnd = roundMillis(cueStart + maxDuration);
                }
                if (c < chunkTexts.size() - 1 && segEnd - cueEnd > minGap) {
                    cursor = roundMillis(cueEnd + Math.min(minGap, (segEnd - cueEnd) * 0.25));
                } else {
                    cursor = cueEnd;
                }

                List<String> lines = wrapLines(cueText, maxLines, maxCharsPerLine);
                double actualDuration = Math.max(0.001, cueEnd - cueStart);
                double cps = cueText.length() / actualDuration;
                boolean lineOverflow = lines.stream().anyMatch(l -> l.length() > maxCharsPerLine)
                        || lines.size() > maxLines;
                boolean tooShort = actualDuration < minDuration - 1e-6;
                boolean tooFast = cps > maxCps;
                boolean needsReview = tooShort || tooFast || lineOverflow;

                if (needsReview && segment.transcriptSegmentId() != null) {
                    flaggedSegments.add(segment.transcriptSegmentId());
                }

                cues.add(new SubtitleCue(
                        cueIndex++,
                        segment.transcriptSegmentId(),
                        cueStart,
                        cueEnd,
                        lines,
                        needsReview
                ));
                lastCueEnd = cueEnd;
            }
        }

        return new EngineOutput(cues, flaggedSegments);
    }

    List<String> splitIntoCueChunks(String text, int maxCharsPerCue) {
        if (text.length() <= maxCharsPerCue) {
            return List.of(text);
        }

        List<String> sentences = splitSentences(text);
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        for (String sentence : sentences) {
            if (sentence.length() > maxCharsPerCue) {
                if (!current.isEmpty()) {
                    chunks.add(current.toString().trim());
                    current.setLength(0);
                }
                chunks.addAll(splitByWords(sentence, maxCharsPerCue));
                continue;
            }

            if (current.isEmpty()) {
                current.append(sentence);
            } else if (current.length() + 1 + sentence.length() <= maxCharsPerCue) {
                current.append(' ').append(sentence);
            } else {
                chunks.add(current.toString().trim());
                current.setLength(0);
                current.append(sentence);
            }
        }

        if (!current.isEmpty()) {
            chunks.add(current.toString().trim());
        }

        return chunks;
    }

    List<String> wrapLines(String text, int maxLines, int maxCharsPerLine) {
        if (text.length() <= maxCharsPerLine || maxLines == 1) {
            return List.of(text);
        }

        // Prefer balanced two-line split near midpoint at a word boundary
        if (maxLines == 2) {
            String[] words = text.split("\\s+");
            if (words.length >= 2) {
                int bestSplit = -1;
                int bestDiff = Integer.MAX_VALUE;
                StringBuilder left = new StringBuilder();
                for (int i = 0; i < words.length - 1; i++) {
                    if (i > 0) left.append(' ');
                    left.append(words[i]);
                    int rightLen = text.length() - left.length() - 1;
                    if (left.length() <= maxCharsPerLine && rightLen <= maxCharsPerLine) {
                        int diff = Math.abs(left.length() - rightLen);
                        if (diff < bestDiff) {
                            bestDiff = diff;
                            bestSplit = i;
                        }
                    }
                }
                if (bestSplit >= 0) {
                    String line1 = joinWords(words, 0, bestSplit + 1);
                    String line2 = joinWords(words, bestSplit + 1, words.length);
                    return List.of(line1, line2);
                }
            }
        }

        return splitByWords(text, maxCharsPerLine);
    }

    private List<String> splitSentences(String text) {
        List<String> sentences = new ArrayList<>();
        Matcher matcher = SENTENCE_END_PATTERN.matcher(text);
        while (matcher.find()) {
            String part = matcher.group().trim();
            if (!part.isEmpty()) {
                sentences.add(part);
            }
        }
        return sentences.isEmpty() ? List.of(text) : sentences;
    }

    private List<String> splitByWords(String text, int maxChars) {
        String[] words = text.split("\\s+");
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        for (String word : words) {
            if (current.isEmpty()) {
                current.append(word);
            } else if (current.length() + 1 + word.length() <= maxChars) {
                current.append(' ').append(word);
            } else {
                parts.add(current.toString());
                current.setLength(0);
                current.append(word);
            }
        }
        if (!current.isEmpty()) {
            parts.add(current.toString());
        }
        return parts;
    }

    private String joinWords(String[] words, int startInclusive, int endExclusive) {
        StringBuilder sb = new StringBuilder();
        for (int i = startInclusive; i < endExclusive; i++) {
            if (i > startInclusive) sb.append(' ');
            sb.append(words[i]);
        }
        return sb.toString();
    }

    private String normalizeWhitespace(String input) {
        if (input == null) {
            return "";
        }
        return input.trim().replaceAll("\\s+", " ");
    }

    private double roundMillis(double seconds) {
        return Math.round(seconds * 1000.0) / 1000.0;
    }

    public record EngineOutput(List<SubtitleCue> cues, Set<UUID> flaggedTranscriptSegmentIds) {
    }
}
