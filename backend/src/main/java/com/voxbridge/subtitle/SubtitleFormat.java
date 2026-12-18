package com.voxbridge.subtitle;

public enum SubtitleFormat {
    SRT("srt", "application/x-subrip"),
    VTT("vtt", "text/vtt");

    private final String extension;
    private final String mediaType;

    SubtitleFormat(String extension, String mediaType) {
        this.extension = extension;
        this.mediaType = mediaType;
    }

    public String getExtension() {
        return extension;
    }

    public String getMediaType() {
        return mediaType;
    }
}
