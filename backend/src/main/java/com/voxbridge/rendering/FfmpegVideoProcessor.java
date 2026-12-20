package com.voxbridge.rendering;

import com.voxbridge.audio.AudioProcessingException;
import com.voxbridge.audio.FfmpegProperties;
import com.voxbridge.audio.ProcessRunner;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

@Component
public class FfmpegVideoProcessor implements VideoProcessor {

    private final ProcessRunner processRunner;
    private final FfmpegProperties ffmpegProperties;

    public FfmpegVideoProcessor(ProcessRunner processRunner, FfmpegProperties ffmpegProperties) {
        this.processRunner = processRunner;
        this.ffmpegProperties = ffmpegProperties;
    }

    @Override
    public void renderWithSubtitles(
            Path sourceVideo,
            Path srtFile,
            Path outputVideo,
            RenderMode mode,
            String languageCode
    ) {
        if (mode == null || mode == RenderMode.NONE) {
            throw new IllegalArgumentException("RenderMode must be SOFT or HARD");
        }

        Path workDir = sourceVideo.getParent();
        String inputName = sourceVideo.getFileName().toString();
        String srtName = srtFile.getFileName().toString();
        String outputName = outputVideo.getFileName().toString();
        String lang = (languageCode != null && !languageCode.isBlank()) ? languageCode : "und";

        List<String> command = switch (mode) {
            case SOFT -> List.of(
                    ffmpegProperties.ffmpegPath(),
                    "-y",
                    "-i", inputName,
                    "-i", srtName,
                    "-c:v", "copy",
                    "-c:a", "copy",
                    "-c:s", "mov_text",
                    "-metadata:s:s:0", "language=" + lang,
                    outputName
            );
            case HARD -> List.of(
                    ffmpegProperties.ffmpegPath(),
                    "-y",
                    "-i", inputName,
                    "-vf", "subtitles=" + srtName,
                    "-c:a", "copy",
                    outputName
            );
            case NONE -> throw new IllegalArgumentException("Unsupported mode NONE");
        };

        Duration timeout = Duration.ofSeconds(Math.max(60, ffmpegProperties.timeoutSeconds() * 2));
        ProcessRunner.ProcessResult result = processRunner.run(command, workDir, timeout);
        if (result.exitCode() != 0) {
            String output = result.output() == null ? "" : result.output().trim();
            if (output.length() > 400) {
                output = output.substring(output.length() - 400);
            }
            throw new AudioProcessingException("FFmpeg video rendering (" + mode + ") failed: " + output);
        }
    }
}
