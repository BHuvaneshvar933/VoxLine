package com.voxbridge.auth;

import com.voxbridge.user.UserProfileResponse;

public record AuthResponse(
        String accessToken,
        String tokenType,
        long expiresInMs,
        UserProfileResponse user
) {
    public static AuthResponse bearer(String token, long expiresInMs, UserProfileResponse user) {
        return new AuthResponse(token, "Bearer", expiresInMs, user);
    }
}
