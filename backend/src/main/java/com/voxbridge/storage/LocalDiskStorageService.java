package com.voxbridge.storage;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * Temp-directory-backed StorageService used in automated tests when Docker/MinIO is unavailable.
 */
@Service
@ConditionalOnProperty(name = "voxbridge.storage.provider", havingValue = "local")
public class LocalDiskStorageService implements StorageService {

    private final Path baseDir;

    public LocalDiskStorageService(StorageProperties properties) throws IOException {
        String configured = properties.localBaseDir();
        this.baseDir = (configured != null && !configured.isBlank())
                ? Path.of(configured)
                : Files.createTempDirectory("voxbridge-storage-");
        Files.createDirectories(this.baseDir);
    }

    private Path resolveKey(String key) {
        Path resolved = baseDir.resolve(key).normalize();
        if (!resolved.startsWith(baseDir)) {
            throw new StorageException("Invalid storage key: " + key);
        }
        return resolved;
    }

    @Override
    public void upload(String key, InputStream content, long contentLength, String contentType) {
        try {
            Path target = resolveKey(key);
            Files.createDirectories(target.getParent());
            Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            throw new StorageException("Failed to write local object: " + key, ex);
        }
    }

    @Override
    public void uploadFile(String key, Path filePath, String contentType) {
        try {
            Path target = resolveKey(key);
            Files.createDirectories(target.getParent());
            Files.copy(filePath, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            throw new StorageException("Failed to write local file: " + key, ex);
        }
    }

    @Override
    public InputStream download(String key) {
        try {
            Path target = resolveKey(key);
            if (!Files.exists(target)) {
                throw new StorageException("Object not found: " + key);
            }
            return Files.newInputStream(target);
        } catch (IOException ex) {
            throw new StorageException("Failed to read local object: " + key, ex);
        }
    }

    @Override
    public String generatePresignedDownloadUrl(String key, Duration ttl) {
        return "local://" + key;
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(resolveKey(key));
        } catch (IOException ex) {
            throw new StorageException("Failed to delete local object: " + key, ex);
        }
    }

    @Override
    public void deletePrefix(String prefix) {
        Path root = resolveKey(prefix);
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder())
                    .forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException ignored) {
                        }
                    });
        } catch (IOException ex) {
            throw new StorageException("Failed to delete local prefix: " + prefix, ex);
        }
    }

    @Override
    public boolean exists(String key) {
        return Files.exists(resolveKey(key));
    }
}
