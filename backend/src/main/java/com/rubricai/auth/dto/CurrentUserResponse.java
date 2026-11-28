package com.rubricai.auth.dto;

import com.rubricai.auth.user.Role;
import java.util.UUID;

public record CurrentUserResponse(UUID id, String email, Role role) {
}
