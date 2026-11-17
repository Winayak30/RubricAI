package com.rubricai.auth.security;

import com.rubricai.auth.user.Role;
import com.rubricai.common.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Signs and verifies access tokens (JWT, HS256).
 *
 * <p>Token contents: {@code sub} = user id, {@code role} = TEACHER or STUDENT, {@code iat}, {@code exp}.
 * No email or other personal data goes into the token, because a JWT is only signed, not encrypted:
 * anyone holding it can read its payload.
 *
 * <p>The role is trusted from the token until it expires, with no database check per request. That keeps
 * requests cheap and the API stateless. The cost is that a role change or account removal only takes
 * effect when the token expires, which is why the TTL is short and set by JWT_TTL_MINUTES. v2 has no
 * way to change a role or delete a user, so this does not matter yet.
 */
@Service
public class JwtService {

    private static final String ROLE_CLAIM = "role";

    private final SecretKey key;
    private final Duration ttl;
    private final Clock clock;
    private final JwtParser parser;

    public JwtService(JwtProperties properties, Clock clock, ObjectProvider<JwtSecretStartupCheck> secretCheck) {
        // Nothing else depends on the startup check, so Spring could build this service first and jjwt would
        // fail with a generic WeakKeyException. Asking for the check here forces it to run first, so a bad
        // secret produces a clear message that names JWT_SECRET. The check bean does not exist under the
        // test profile, in which case this is a no-op.
        secretCheck.getIfAvailable();

        // hmacShaKeyFor throws WeakKeyException for keys under 256 bits, a second line of defence
        // behind JwtSecretStartupCheck.
        this.key = Keys.hmacShaKeyFor(properties.secret().getBytes(StandardCharsets.UTF_8));
        this.ttl = Duration.ofMinutes(properties.ttlMinutes());
        this.clock = clock;
        this.parser = Jwts.parser()
                // verifyWith(SecretKey) only accepts HMAC signatures. Unsigned tokens ("alg":"none") and
                // tokens signed with another algorithm are rejected, which closes the classic
                // algorithm-confusion attacks.
                .verifyWith(key)
                // Use our injectable clock for the expiry check so time can be controlled in tests.
                .clock(() -> Date.from(this.clock.instant()))
                .build();
    }

    public IssuedToken issue(UUID userId, Role role) {
        Instant now = clock.instant();
        // JWT times have one-second precision. Truncate so the expiry we report to the client is
        // exactly the expiry inside the token.
        Instant issuedAt = now.truncatedTo(ChronoUnit.SECONDS);
        Instant expiresAt = issuedAt.plus(ttl);
        String token = Jwts.builder()
                .subject(userId.toString())
                .claim(ROLE_CLAIM, role.name())
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiresAt))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        return new IssuedToken(token, expiresAt);
    }

    /**
     * Verifies the signature and expiry and returns the caller, or empty for ANY problem: malformed,
     * tampered, wrongly signed, expired, or missing claims. The caller deliberately cannot tell which,
     * so responses never reveal why a token was refused.
     */
    public Optional<AuthenticatedUser> parse(String token) {
        try {
            Claims claims = parser.parseSignedClaims(token).getPayload();
            // jjwt does not insist on an expiry. We do: a token that never expires is never accepted.
            if (claims.getExpiration() == null || claims.getSubject() == null) {
                return Optional.empty();
            }
            String roleName = claims.get(ROLE_CLAIM, String.class);
            if (roleName == null) {
                return Optional.empty(); // Role.valueOf(null) would throw NullPointerException
            }
            UUID userId = UUID.fromString(claims.getSubject());
            Role role = Role.valueOf(roleName);
            return Optional.of(new AuthenticatedUser(userId, role));
        } catch (JwtException | IllegalArgumentException e) {
            // IllegalArgumentException covers a blank token, a bad UUID, and an unknown role name.
            // Not logged above debug, and the token itself is never logged.
            return Optional.empty();
        }
    }
}
