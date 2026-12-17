package com.voxbridge.video;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "video_files")
public class VideoFile {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @Column(name = "storage_key", nullable = false, unique = true, length = 512)
    private String storageKey;

    @Column(nullable = false)
    private long size;

    @Column
    private Double duration;

    @Column(nullable = false, length = 20)
    private String format;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected VideoFile() {
    }

    public VideoFile(
            UUID id,
            UUID userId,
            String originalFilename,
            String storageKey,
            long size,
            String format
    ) {
        this.id = id != null ? id : UUID.randomUUID();
        this.userId = userId;
        this.originalFilename = originalFilename;
        this.storageKey = storageKey;
        this.size = size;
        this.format = format;
        this.createdAt = Instant.now();
    }

    @PrePersist
    void prePersist() {
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public long getSize() {
        return size;
    }

    public Double getDuration() {
        return duration;
    }

    public void setDuration(Double duration) {
        this.duration = duration;
    }

    public String getFormat() {
        return format;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
