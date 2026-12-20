package com.voxbridge.rendering;

import java.nio.file.Path;

public interface VideoProcessor {

    void renderWithSubtitles(
            Path sourceVideo,
            Path srtFile,
            Path outputVideo,
            RenderMode mode,
            String languageCode
    );
}
