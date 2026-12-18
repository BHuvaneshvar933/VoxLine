package com.voxbridge.translation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TranslatedSegmentRepository extends JpaRepository<TranslatedSegment, UUID> {

    List<TranslatedSegment> findAllByTranscriptSegmentIdIn(Collection<UUID> transcriptSegmentIds);

    Optional<TranslatedSegment> findByTranscriptSegmentId(UUID transcriptSegmentId);

    void deleteAllByTranscriptSegmentIdIn(Collection<UUID> transcriptSegmentIds);
}
