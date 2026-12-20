package com.voxbridge.job;

import com.voxbridge.rendering.RenderMode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "processing_jobs")
public class ProcessingJob {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "video_id", nullable = false)
    private UUID videoId;

    @Column(name = "source_language", nullable = false, length = 20)
    private String sourceLanguage;

    @Column(name = "target_language", nullable = false, length = 20)
    private String targetLanguage;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private JobStatus status;

    @Column(nullable = false)
    private int progress;

    @Column(name = "glossary_json", columnDefinition = "TEXT")
    private String glossaryJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "render_mode", nullable = false, length = 16)
    private RenderMode renderMode = RenderMode.NONE;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ProcessingJob() {
    }

    public ProcessingJob(
            UUID userId,
            UUID videoId,
            String sourceLanguage,
            String targetLanguage,
            JobStatus status,
            int progress
    ) {
        this.id = UUID.randomUUID();
        this.userId = userId;
        this.videoId = videoId;
        this.sourceLanguage = sourceLanguage;
        this.targetLanguage = targetLanguage;
        this.status = status;
        this.progress = progress;
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PrePersist
    void prePersist() {
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
        Instant now = Instant.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        if (this.updatedAt == null) {
            this.updatedAt = now;
        }
    }

    @PreUpdate
    void preUpdate() {
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getVideoId() {
        return videoId;
    }

    public String getSourceLanguage() {
        return sourceLanguage;
    }

    public void setSourceLanguage(String sourceLanguage) {
        this.sourceLanguage = sourceLanguage;
    }

    public String getTargetLanguage() {
        return targetLanguage;
    }

    public JobStatus getStatus() {
        return status;
    }

    public void setStatus(JobStatus status) {
        this.status = status;
    }

    public int getProgress() {
        return progress;
    }

    public void setProgress(int progress) {
        this.progress = progress;
    }

    public String getGlossaryJson() {
        return glossaryJson;
    }

    public void setGlossaryJson(String glossaryJson) {
        this.glossaryJson = glossaryJson;
    }

    public RenderMode getRenderMode() {
        return renderMode != null ? renderMode : RenderMode.NONE;
    }

    public void setRenderMode(RenderMode renderMode) {
        this.renderMode = renderMode != null ? renderMode : RenderMode.NONE;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
