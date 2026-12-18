package com.voxbridge.subtitle;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SubtitleFileRepository extends JpaRepository<SubtitleFile, UUID> {

    List<SubtitleFile> findAllByJobIdOrderByFormatAsc(UUID jobId);

    Optional<SubtitleFile> findByIdAndJobId(UUID id, UUID jobId);

    void deleteAllByJobId(UUID jobId);
}
