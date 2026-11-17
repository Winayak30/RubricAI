package com.rubricai.auth.dto;

import com.rubricai.auth.user.Role;
import java.time.Instant;
import java.util.UUID;

/** Registration result. Contains no password or hash, only what the client needs to know. */
public record RegisterResponse(UUID id, String email, Role role, Instant createdAt) {
}
