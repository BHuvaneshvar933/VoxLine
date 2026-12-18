package com.voxbridge.transcription;

import java.nio.file.Path;

public interface TranscriptionProvider {

    TranscriptionResult transcribe(Path audioFile, String languageHint);
}
