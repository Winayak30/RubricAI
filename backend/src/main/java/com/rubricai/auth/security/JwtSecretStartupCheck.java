package com.rubricai.auth.security;

import com.rubricai.common.config.JwtProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Refuses to start the app with a missing, blank or short JWT secret. A weak secret would let anyone
 * forge tokens, so we fail at boot instead of running insecurely.
 *
 * <p>Skipped under the {@code test} profile, which supplies its own fixed test-only secret.
 * (jjwt itself still rejects keys under 256 bits when {@link JwtService} builds its key.)
 *
 * <p>An entirely unset JWT_SECRET already fails earlier, because application.yml has no default for
 * the placeholder.
 */
@Component
@Profile("!test")
public class JwtSecretStartupCheck {

    /** HS256 needs a 256-bit key. UTF-8 never uses fewer bytes than characters, so 32 chars is enough. */
    static final int MIN_SECRET_LENGTH = 32;

    public JwtSecretStartupCheck(JwtProperties properties) {
        String secret = properties.secret();
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("JWT_SECRET is not set. Provide a random secret of at least "
                    + MIN_SECRET_LENGTH + " characters (see .env.example).");
        }
        if (secret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException("JWT_SECRET is too short (" + secret.length() + " characters). "
                    + "HS256 needs at least " + MIN_SECRET_LENGTH + ".");
        }
    }
}
