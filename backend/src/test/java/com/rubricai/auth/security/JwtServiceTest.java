package com.rubricai.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rubricai.auth.user.Role;
import com.rubricai.common.config.JwtProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

/** JwtService and the startup secret check in isolation: no Spring context, no containers. */
class JwtServiceTest {

    private static final String SECRET = "unit-test-secret-unit-test-secret-0123456789";
    /** Stands in for the startup-check bean, which does not exist under the test profile. */
    private static final ObjectProvider<JwtSecretStartupCheck> NO_CHECK = new StaticListableBeanFactory().getBeanProvider(JwtSecretStartupCheck.class);

    private static final Instant NOW = Instant.parse("2030-01-01T12:00:00.500Z");

    private static JwtService service(Clock clock, long ttlMinutes) {
        return new JwtService(new JwtProperties(SECRET, ttlMinutes), clock, NO_CHECK);
    }

    @Test
    void roundTripReturnsTheSameUserAndRole() {
        JwtService jwt = service(Clock.fixed(NOW, ZoneOffset.UTC), 60);
        UUID id = UUID.randomUUID();

        IssuedToken token = jwt.issue(id, Role.TEACHER);

        assertThat(jwt.parse(token.token())).hasValue(new AuthenticatedUser(id, Role.TEACHER));
    }

    @Test
    void reportedExpiryEqualsTtlFromIssueTimeAtSecondPrecision() {
        JwtService jwt = service(Clock.fixed(NOW, ZoneOffset.UTC), 60);

        IssuedToken token = jwt.issue(UUID.randomUUID(), Role.STUDENT);

        assertThat(token.expiresAt()).isEqualTo(Instant.parse("2030-01-01T13:00:00Z"));
    }

    @Test
    void tokenIsAcceptedUntilExpiryAndRejectedAfter() {
        UUID id = UUID.randomUUID();
        String token = service(Clock.fixed(NOW, ZoneOffset.UTC), 10).issue(id, Role.STUDENT).token();

        JwtService nineMinutesLater = service(Clock.fixed(NOW.plus(Duration.ofMinutes(9)), ZoneOffset.UTC), 10);
        JwtService elevenMinutesLater = service(Clock.fixed(NOW.plus(Duration.ofMinutes(11)), ZoneOffset.UTC), 10);

        assertThat(nineMinutesLater.parse(token)).isPresent();
        assertThat(elevenMinutesLater.parse(token)).isEmpty();
    }

    @Test
    void parseReturnsEmptyForNullBlankAndGarbage() {
        JwtService jwt = service(Clock.fixed(NOW, ZoneOffset.UTC), 60);

        assertThat(jwt.parse(null)).isEmpty();
        assertThat(jwt.parse("")).isEmpty();
        assertThat(jwt.parse("   ")).isEmpty();
        assertThat(jwt.parse("a.b.c")).isEmpty();
        assertThat(jwt.parse("not-a-jwt")).isEmpty();
    }

    @Test
    void tokenFromAServiceWithADifferentSecretIsRejected() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        String token = new JwtService(new JwtProperties("another-secret-another-secret-another-1234", 60), clock, NO_CHECK)
                .issue(UUID.randomUUID(), Role.TEACHER).token();

        assertThat(service(clock, 60).parse(token)).isEmpty();
    }

    @Test
    void secretShorterThan256BitsIsRefusedByJjwt() {
        assertThatThrownBy(() -> new JwtService(new JwtProperties("too-short", 60), Clock.systemUTC(), NO_CHECK))
                .isInstanceOf(RuntimeException.class);
    }

    // ------------------------------------------------------------ startup secret check

    @Test
    void startupCheckRejectsMissingBlankAndShortSecrets() {
        assertThatThrownBy(() -> new JwtSecretStartupCheck(new JwtProperties(null, 60)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_SECRET");
        assertThatThrownBy(() -> new JwtSecretStartupCheck(new JwtProperties("   ", 60)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtSecretStartupCheck(new JwtProperties("x".repeat(31), 60)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("too short");
    }

    @Test
    void startupCheckAcceptsExactlyThirtyTwoCharacters() {
        new JwtSecretStartupCheck(new JwtProperties("x".repeat(32), 60)); // does not throw
    }
}
