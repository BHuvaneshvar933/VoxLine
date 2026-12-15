package com.voxbridge;

import com.voxbridge.user.User;
import com.voxbridge.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies Flyway migrations and JPA persistence against a real PostgreSQL container.
 * Skipped automatically when Docker is not running.
 */
@SpringBootTest(properties = {
        "voxbridge.security.jwt.secret=testcontainers-postgres-secret-key-at-least-32-bytes",
        "voxbridge.security.jwt.expiration-ms=3600000"
})
@Testcontainers(disabledWithoutDocker = true)
class PostgresFlywayContainerTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private UserRepository userRepository;

    @Test
    void flywayAppliesSchemaAndPersistsUser() {
        User saved = userRepository.save(new User("Container User", "tc@voxbridge.dev", "$2a$10$hash"));

        assertThat(saved.getId()).isNotNull();
        assertThat(userRepository.findByEmailIgnoreCase("TC@VOXBRIDGE.DEV")).isPresent();
    }
}
