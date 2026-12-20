package com.jobstar.auth.model.dto.response;

public record AuthResponse(String accessToken, String refreshToken, UserResponse user) {
}
