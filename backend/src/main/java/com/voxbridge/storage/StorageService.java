package com.voxbridge.storage;

import java.io.InputStream;
import java.nio.file.Path;
import java.time.Duration;

/**
 * Abstraction over object storage backends (MinIO for local dev, OCI Object Storage S3-compatible API for cloud).
 */
public interface StorageService {

    void upload(String key, InputStream content, long contentLength, String contentType);

    void uploadFile(String key, Path filePath, String contentType);

    InputStream download(String key);

    String generatePresignedDownloadUrl(String key, Duration ttl);

    void delete(String key);

    void deletePrefix(String prefix);

    boolean exists(String key);
}
