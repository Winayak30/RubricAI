package com.rubricai.auth.security;

import java.time.Instant;

/** A freshly signed token and the moment it stops being valid. */
public record IssuedToken(String token, Instant expiresAt) {
}
