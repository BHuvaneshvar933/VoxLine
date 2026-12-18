package com.voxbridge.subtitle;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

@Component
public class SubtitleFormatter {

    public String toSrt(List<SubtitleCue> cues) {
        StringBuilder sb = new StringBuilder();
        for (SubtitleCue cue : cues) {
            sb.append(cue.index()).append('\n');
            sb.append(formatTimestamp(cue.startTime(), ','))
                    .append(" --> ")
                    .append(formatTimestamp(cue.endTime(), ','))
                    .append('\n');
            sb.append(cue.joinedText()).append("\n\n");
        }
        return sb.toString();
    }

    public String toVtt(List<SubtitleCue> cues) {
        StringBuilder sb = new StringBuilder("WEBVTT\n\n");
        for (SubtitleCue cue : cues) {
            sb.append(formatTimestamp(cue.startTime(), '.'))
                    .append(" --> ")
                    .append(formatTimestamp(cue.endTime(), '.'))
                    .append('\n');
            sb.append(cue.joinedText()).append("\n\n");
        }
        return sb.toString();
    }

    String formatTimestamp(double totalSeconds, char millisSeparator) {
        long totalMillis = Math.max(0L, Math.round(totalSeconds * 1000.0));
        long hours = totalMillis / 3_600_000;
        long minutes = (totalMillis % 3_600_000) / 60_000;
        long seconds = (totalMillis % 60_000) / 1000;
        long millis = totalMillis % 1000;
        return String.format(Locale.ROOT, "%02d:%02d:%02d%c%03d", hours, minutes, seconds, millisSeparator, millis);
    }
}
