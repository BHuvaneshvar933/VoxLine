package com.voxbridge.job;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JobStageRepository extends JpaRepository<JobStage, UUID> {

    List<JobStage> findAllByJobId(UUID jobId);

    Optional<JobStage> findByJobIdAndStageName(UUID jobId, StageName stageName);
}
