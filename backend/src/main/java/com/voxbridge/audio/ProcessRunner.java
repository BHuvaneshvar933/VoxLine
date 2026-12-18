package com.voxbridge.audio;

import java.time.Duration;
import java.util.List;

public interface ProcessRunner {

    ProcessResult run(List<String> command, Duration timeout);

    record ProcessResult(int exitCode, String output) {
    }
}
