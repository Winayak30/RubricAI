package com.rubricai.auth.security;

import com.rubricai.auth.user.Role;
import java.util.UUID;

/**
 * The authenticated caller, built from the JWT alone (no database lookup per request). Controllers can
 * receive it with {@code @AuthenticationPrincipal AuthenticatedUser user}.
 */
public record AuthenticatedUser(UUID id, Role role) {
}
