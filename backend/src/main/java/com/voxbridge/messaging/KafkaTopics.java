package com.voxbridge.messaging;

public final class KafkaTopics {

    public static final String VIDEO_UPLOADED = "video.uploaded";
    public static final String AUDIO_EXTRACTED = "audio.extracted";
    public static final String TRANSCRIPTION_COMPLETED = "transcription.completed";
    public static final String TRANSLATION_COMPLETED = "translation.completed";
    public static final String SUBTITLES_GENERATED = "subtitles.generated";
    public static final String JOB_COMPLETED = "job.completed";
    public static final String JOB_FAILED = "job.failed";

    private KafkaTopics() {
    }

    public static String dlt(String topic) {
        return topic + ".dlt";
    }
}
