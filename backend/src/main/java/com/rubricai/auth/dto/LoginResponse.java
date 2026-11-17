package com.rubricai.auth.dto;

import com.rubricai.auth.user.Role;
import java.time.Instant;

/**
 * @param accessToken the signed JWT, sent back as {@code Authorization: Bearer <accessToken>}
 * @param tokenType   always "Bearer"
 * @param expiresAt   when the token stops being accepted (UTC)
 * @param role        the user's role, so the frontend can pick the right pages
 */
public record LoginResponse(String accessToken, String tokenType, Instant expiresAt, Role role) {
}
