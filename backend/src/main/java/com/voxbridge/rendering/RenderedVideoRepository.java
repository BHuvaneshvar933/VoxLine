package com.voxbridge.rendering;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RenderedVideoRepository extends JpaRepository<RenderedVideo, UUID> {

    List<RenderedVideo> findAllByJobIdOrderByCreatedAtDesc(UUID jobId);

    Optional<RenderedVideo> findByIdAndJobId(UUID id, UUID jobId);

    Optional<RenderedVideo> findByJobIdAndRenderMode(UUID jobId, RenderMode renderMode);
}
