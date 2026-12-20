package com.voxbridge.audio;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Component
public class SystemProcessRunner implements ProcessRunner {

    @Override
    public ProcessResult run(List<String> command, Duration timeout) {
        return run(command, null, timeout);
    }

    @Override
    public ProcessResult run(List<String> command, Path workingDirectory, Duration timeout) {
        ProcessBuilder builder = new ProcessBuilder(command);
        if (workingDirectory != null) {
            builder.directory(workingDirectory.toFile());
        }
        builder.redirectErrorStream(true);

        try {
            Process process = builder.start();
            byte[] outputBytes = process.getInputStream().readAllBytes();
            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new AudioProcessingException("Command timed out after " + timeout.toSeconds() + "s: " + command.get(0));
            }
            String output = new String(outputBytes, StandardCharsets.UTF_8);
            return new ProcessResult(process.exitValue(), output);
        } catch (IOException ex) {
            throw new AudioProcessingException("Failed to execute '" + command.get(0) + "'. Ensure FFmpeg is installed and on PATH.", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AudioProcessingException("Interrupted while running " + command.get(0), ex);
        }
    }
}
