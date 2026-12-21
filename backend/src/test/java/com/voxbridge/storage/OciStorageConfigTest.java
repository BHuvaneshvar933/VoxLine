package com.voxbridge.storage;

import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import static org.assertj.core.api.Assertions.assertThat;

class OciStorageConfigTest {

    @Test
    void buildsS3ClientAndPresignerForOciCompatibleEndpoint() {
        StorageProperties ociProps = new StorageProperties(
                "s3",
                "https://mynamespace.compat.objectstorage.ap-hyderabad-1.oraclecloud.com",
                "ap-hyderabad-1",
                "voxbridge",
                "oci-customer-secret-access-key",
                "oci-customer-secret-key",
                true,
                false,
                15,
                null
        );

        S3StorageConfig config = new S3StorageConfig();
        try (S3Client client = config.s3Client(ociProps);
             S3Presigner presigner = config.s3Presigner(ociProps)) {
            assertThat(client).isNotNull();
            assertThat(presigner).isNotNull();
            assertThat(client.serviceClientConfiguration().endpointOverride())
                    .contains(java.net.URI.create("https://mynamespace.compat.objectstorage.ap-hyderabad-1.oraclecloud.com"));
        }
    }
}
