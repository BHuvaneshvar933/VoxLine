package com.voxbridge.transcription;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "transcript_segments")
public class TranscriptSegment {

    @Id
    private UUID id;

    @Column(name = "job_id", nullable = false)
    private UUID jobId;

    @Column(name = "segment_index", nullable = false)
    private int segmentIndex;

    @Column(name = "start_time", nullable = false)
    private double startTime;

    @Column(name = "end_time", nullable = false)
    private double endTime;

    @Column(name = "original_text", nullable = false, columnDefinition = "TEXT")
    private String originalText;

    protected TranscriptSegment() {
    }

    public TranscriptSegment(UUID jobId, int segmentIndex, double startTime, double endTime, String originalText) {
        this.id = UUID.randomUUID();
        this.jobId = jobId;
        this.segmentIndex = segmentIndex;
        this.startTime = startTime;
        this.endTime = endTime;
        this.originalText = originalText;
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

    public UUID getJobId() {
        return jobId;
    }

    public int getSegmentIndex() {
        return segmentIndex;
    }

    public double getStartTime() {
        return startTime;
    }

    public double getEndTime() {
        return endTime;
    }

    public String getOriginalText() {
        return originalText;
    }
}
