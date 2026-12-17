package com.voxbridge.video;

import com.voxbridge.common.BadRequestException;
import com.voxbridge.common.ResourceNotFoundException;
import com.voxbridge.storage.StorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class VideoService {

    private static final Logger log = LoggerFactory.getLogger(VideoService.class);

    private static final Map<String, Set<String>> ALLOWED_MIME_TYPES = Map.of(
            "mp4", Set.of("video/mp4", "application/octet-stream"),
            "mov", Set.of("video/quicktime", "application/octet-stream"),
            "mkv", Set.of("video/x-matroska", "video/matroska", "application/octet-stream")
    );

    private final VideoFileRepository videoFileRepository;
    private final StorageService storageService;
    private final VideoProperties videoProperties;

    public VideoService(
            VideoFileRepository videoFileRepository,
            StorageService storageService,
            VideoProperties videoProperties
    ) {
        this.videoFileRepository = videoFileRepository;
        this.storageService = storageService;
        this.videoProperties = videoProperties;
    }

    /**
     * Streams an uploaded video file to a temporary disk file and uploads it to object storage
     * without buffering the entire file in application heap memory.
     */
    @Transactional
    public VideoUploadResponse uploadVideo(UUID userId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Video file must not be empty");
        }
        if (file.getSize() > videoProperties.maxFileSizeBytes()) {
            throw new BadRequestException("Video file exceeds maximum allowed size of " + videoProperties.maxFileSizeBytes() + " bytes");
        }

        String originalFilename = sanitizeFilename(file.getOriginalFilename());
        String format = extractAndValidateFormat(originalFilename, file.getContentType());

        UUID videoId = UUID.randomUUID();
        String storageKey = String.format("users/%s/videos/%s.%s", userId, videoId, format);
        String contentType = resolveContentType(format, file.getContentType());

        Path tempFile = null;
        try {
            tempFile = Files.createTempFile("voxbridge-upload-", "." + format);
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, tempFile, StandardCopyOption.REPLACE_EXISTING);
            }
            storageService.uploadFile(storageKey, tempFile, contentType);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to stream uploaded video file", ex);
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException cleanupEx) {
                    log.warn("Failed to delete temp upload file {}: {}", tempFile, cleanupEx.getMessage());
                }
            }
        }

        VideoFile videoFile = new VideoFile(
                videoId,
                userId,
                originalFilename,
                storageKey,
                file.getSize(),
                format
        );
        VideoFile saved = videoFileRepository.save(videoFile);
        log.info("Uploaded videoId={} userId={} format={} size={}", saved.getId(), userId, format, saved.getSize());
        return VideoUploadResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<VideoUploadResponse> listUserVideos(UUID userId) {
        return videoFileRepository.findAllByUserIdOrderByCreatedAtDesc(userId)
                .stream()
                .map(VideoUploadResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public VideoUploadResponse getUserVideo(UUID userId, UUID videoId) {
        VideoFile videoFile = videoFileRepository.findByIdAndUserId(videoId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found"));
        return VideoUploadResponse.from(videoFile);
    }

    private String sanitizeFilename(String rawFilename) {
        if (rawFilename == null || rawFilename.isBlank()) {
            throw new BadRequestException("Original filename is required");
        }
        String baseName = Path.of(rawFilename).getFileName().toString().trim();
        if (baseName.isEmpty()) {
            throw new BadRequestException("Original filename is invalid");
        }
        return baseName.length() > 255 ? baseName.substring(0, 255) : baseName;
    }

    private String extractAndValidateFormat(String filename, String contentType) {
        int lastDot = filename.lastIndexOf('.');
        if (lastDot < 0 || lastDot == filename.length() - 1) {
            throw new BadRequestException("Video file must include a supported extension (mp4, mov, mkv)");
        }
        String ext = filename.substring(lastDot + 1).toLowerCase(Locale.ROOT);
        List<String> allowed = videoProperties.allowedFormats() != null && !videoProperties.allowedFormats().isEmpty()
                ? videoProperties.allowedFormats()
                : List.of("mp4", "mov", "mkv");

        if (!allowed.contains(ext)) {
            throw new BadRequestException("Unsupported video format '" + ext + "'. Supported formats: " + String.join(", ", allowed));
        }

        if (contentType != null && !contentType.isBlank()) {
            String normalizedContentType = contentType.toLowerCase(Locale.ROOT).split(";")[0].trim();
            Set<String> expectedTypes = ALLOWED_MIME_TYPES.getOrDefault(ext, Set.of());
            if (!expectedTypes.contains(normalizedContentType) && !normalizedContentType.startsWith("video/")) {
                throw new BadRequestException("Content type '" + normalizedContentType + "' does not match video format '" + ext + "'");
            }
        }
        return ext;
    }

    private String resolveContentType(String format, String suppliedContentType) {
        if (suppliedContentType != null && suppliedContentType.startsWith("video/")) {
            return suppliedContentType;
        }
        return switch (format) {
            case "mov" -> "video/quicktime";
            case "mkv" -> "video/x-matroska";
            default -> "video/mp4";
        };
    }
}
