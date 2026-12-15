package com.voxbridge.auth;

import com.voxbridge.user.User;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String VALID_SECRET = "voxbridge-unit-test-secret-key-at-least-32-bytes";

    @Test
    void generateAndParseTokenRoundTripsUserClaims() {
        JwtService jwtService = new JwtService(new JwtProperties(VALID_SECRET, 3600_000));
        User user = new User("Alice", "alice@voxbridge.dev", "$2a$10$hash");

        String token = jwtService.generateToken(user);

        assertThat(jwtService.extractUserId(token)).isEqualTo(user.getId());
        assertThat(jwtService.extractEmail(token)).isEqualTo("alice@voxbridge.dev");
    }

    @Test
    void rejectsTamperedToken() {
        JwtService jwtService = new JwtService(new JwtProperties(VALID_SECRET, 3600_000));
        User user = new User("Alice", "alice@voxbridge.dev", "$2a$10$hash");
        String token = jwtService.generateToken(user) + "tampered";

        assertThatThrownBy(() -> jwtService.parseClaims(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsShortSecretOnStartup() {
        assertThatThrownBy(() -> new JwtService(new JwtProperties("too-short", 3600_000)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");
    }
}
