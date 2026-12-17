package com.voxbridge.storage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class S3StorageServiceTest {

    @Mock
    private S3Client s3Client;

    @Mock
    private S3Presigner s3Presigner;

    private S3StorageService storageService;

    @BeforeEach
    void setUp() {
        StorageProperties properties = new StorageProperties(
                "s3",
                "http://localhost:9000",
                "us-east-1",
                "voxbridge",
                "minioadmin",
                "minioadmin123",
                true,
                true,
                15,
                null
        );
        storageService = new S3StorageService(s3Client, s3Presigner, properties);
    }

    @Test
    void ensureBucketCreatesBucketWhenMissing() {
        when(s3Client.headBucket(any(HeadBucketRequest.class)))
                .thenThrow(NoSuchBucketException.builder().message("missing").build());

        storageService.ensureBucketIfConfigured();

        verify(s3Client).createBucket(any(software.amazon.awssdk.services.s3.model.CreateBucketRequest.class));
    }

    @Test
    void uploadPutsObjectIntoConfiguredBucket() {
        byte[] payload = "video-bytes".getBytes(StandardCharsets.UTF_8);

        storageService.upload("users/u1/videos/v1.mp4", new ByteArrayInputStream(payload), payload.length, "video/mp4");

        ArgumentCaptor<PutObjectRequest> captor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3Client).putObject(captor.capture(), any(RequestBody.class));
        assertThat(captor.getValue().bucket()).isEqualTo("voxbridge");
        assertThat(captor.getValue().key()).isEqualTo("users/u1/videos/v1.mp4");
        assertThat(captor.getValue().contentType()).isEqualTo("video/mp4");
    }

    @Test
    void existsReturnsFalseOnNoSuchKeyAndDeleteCallsS3() {
        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenThrow(NoSuchKeyException.builder().message("not found").build());

        assertThat(storageService.exists("missing/key.mp4")).isFalse();

        storageService.delete("users/u1/videos/v1.mp4");
        verify(s3Client).deleteObject(any(DeleteObjectRequest.class));
    }
}
