package com.voxbridge.rendering;

import com.voxbridge.audio.AudioProcessingException;
import com.voxbridge.audio.FfmpegProperties;
import com.voxbridge.audio.ProcessRunner;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FfmpegVideoProcessorTest {

    @Test
    void buildsSoftAndHardSubtitleFfmpegCommands() {
        List<List<String>> captured = new ArrayList<>();
        ProcessRunner runner = new ProcessRunner() {
            @Override
            public ProcessResult run(List<String> command, Duration timeout) {
                captured.add(command);
                return new ProcessResult(0, "");
            }

            @Override
            public ProcessResult run(List<String> command, Path workingDirectory, Duration timeout) {
                captured.add(command);
                assertThat(workingDirectory).isEqualTo(Path.of("work"));
                return new ProcessResult(0, "");
            }
        };

        FfmpegVideoProcessor processor = new FfmpegVideoProcessor(
                runner,
                new FfmpegProperties("ffmpeg", "ffprobe", 600, 120)
        );

        Path video = Path.of("work/input.mp4");
        Path srt = Path.of("work/subtitles.srt");
        Path outSoft = Path.of("work/final-soft.mp4");
        Path outHard = Path.of("work/final-hard.mp4");

        processor.renderWithSubtitles(video, srt, outSoft, RenderMode.SOFT, "hi");
        processor.renderWithSubtitles(video, srt, outHard, RenderMode.HARD, "hi");

        assertThat(captured.get(0)).contains("-c:s", "mov_text", "language=hi", "final-soft.mp4");
        assertThat(captured.get(1)).contains("-vf", "subtitles=subtitles.srt", "final-hard.mp4");
    }

    @Test
    void throwsOnNonZeroExitCode() {
        ProcessRunner failingRunner = (cmd, timeout) -> new ProcessRunner.ProcessResult(1, "Filter error");
        FfmpegVideoProcessor processor = new FfmpegVideoProcessor(
                failingRunner,
                new FfmpegProperties("ffmpeg", "ffprobe", 600, 120)
        );

        assertThatThrownBy(() -> processor.renderWithSubtitles(
                Path.of("work/input.mp4"),
                Path.of("work/subtitles.srt"),
                Path.of("work/out.mp4"),
                RenderMode.HARD,
                "en"
        )).isInstanceOf(AudioProcessingException.class)
                .hasMessageContaining("Filter error");
    }
}
