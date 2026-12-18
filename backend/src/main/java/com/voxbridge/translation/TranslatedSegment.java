package com.voxbridge.translation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "translated_segments")
public class TranslatedSegment {

    @Id
    private UUID id;

    @Column(name = "transcript_segment_id", nullable = false, unique = true)
    private UUID transcriptSegmentId;

    @Column(name = "translated_text", nullable = false, columnDefinition = "TEXT")
    private String translatedText;

    @Column(name = "needs_review", nullable = false)
    private boolean needsReview;

    protected TranslatedSegment() {
    }

    public TranslatedSegment(UUID transcriptSegmentId, String translatedText, boolean needsReview) {
        this.id = UUID.randomUUID();
        this.transcriptSegmentId = transcriptSegmentId;
        this.translatedText = translatedText;
        this.needsReview = needsReview;
    }

    @PrePersist
    void prePersist() {
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getTranscriptSegmentId() {
        return transcriptSegmentId;
    }

    public String getTranslatedText() {
        return translatedText;
    }

    public void setTranslatedText(String translatedText) {
        this.translatedText = translatedText;
    }

    public boolean isNeedsReview() {
        return needsReview;
    }

    public void setNeedsReview(boolean needsReview) {
        this.needsReview = needsReview;
    }
}
