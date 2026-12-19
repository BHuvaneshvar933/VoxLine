package com.voxbridge.transcription;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TranscriptSegmentRepository extends JpaRepository<TranscriptSegment, UUID> {

    List<TranscriptSegment> findAllByJobIdOrderBySegmentIndexAsc(UUID jobId);

    Optional<TranscriptSegment> findByIdAndJobId(UUID id, UUID jobId);

    void deleteAllByJobId(UUID jobId);
}
