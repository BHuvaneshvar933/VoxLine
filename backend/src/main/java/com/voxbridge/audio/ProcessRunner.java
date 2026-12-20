package com.voxbridge.audio;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

public interface ProcessRunner {

    ProcessResult run(List<String> command, Duration timeout);

    default ProcessResult run(List<String> command, Path workingDirectory, Duration timeout) {
        return run(command, timeout);
    }

    record ProcessResult(int exitCode, String output) {
    }
}
