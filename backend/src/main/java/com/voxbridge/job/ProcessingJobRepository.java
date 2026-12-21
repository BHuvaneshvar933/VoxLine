package com.voxbridge.job;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProcessingJobRepository extends JpaRepository<ProcessingJob, UUID> {

    Optional<ProcessingJob> findByIdAndUserId(UUID id, UUID userId);

    List<ProcessingJob> findAllByUserIdOrderByCreatedAtDesc(UUID userId);

    List<ProcessingJob> findAllByStatus(JobStatus status);
}
