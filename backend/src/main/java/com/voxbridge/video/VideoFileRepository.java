package com.voxbridge.video;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VideoFileRepository extends JpaRepository<VideoFile, UUID> {

    Optional<VideoFile> findByIdAndUserId(UUID id, UUID userId);

    List<VideoFile> findAllByUserIdOrderByCreatedAtDesc(UUID userId);
}
