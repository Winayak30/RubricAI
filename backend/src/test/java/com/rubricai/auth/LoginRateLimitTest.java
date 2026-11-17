package com.rubricai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rubricai.common.config.RateLimitProperties;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Login throttling: 5 attempts per window per client IP + email. The test profile shortens the
 * window to 6 seconds so the reset can be observed. Each test uses its own random email and IP, so
 * no test shares a counter with another and no Redis cleanup is needed.
 */
class LoginRateLimitTest extends AbstractAuthTest {

    @Autowired
    private RateLimitProperties limits;

    /** A unique, valid-looking IPv4 address per call so counters never overlap between tests. */
    private static String uniqueIp() {
        int n = Math.abs(UUID.randomUUID().hashCode());
        return "10." + (n % 250) + "." + ((n / 250) % 250) + "." + ((n / 62500) % 250 + 1);
    }

    @Test
    void configuredLimitIsFiveAttemptsPerWindow() {
        assertThat(limits.login().maxAttempts()).isEqualTo(5);
        assertThat(limits.login().windowSeconds()).isPositive();
    }

    @Test
    void sixthAttemptInTheWindowReturns429WithRetryAfterAndApiErrorBody() throws Exception {
        String email = uniqueEmail();
        String ip = uniqueIp();
        register(email, PASSWORD, "STUDENT").andExpect(status().isCreated());

        // Attempts 1-5 are processed normally (wrong password => 401).
        for (int i = 1; i <= 5; i++) {
            login(email, "wrong-password", fromIp(ip)).andExpect(status().isUnauthorized());
        }

        // Attempt 6 is refused before any password check, even with the CORRECT password.
        MvcResult blocked = login(email, PASSWORD, fromIp(ip))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(jsonPath("$.path").value("/api/auth/login"))
                .andExpect(jsonPath("$.fieldErrors").isArray())
                .andReturn();

        String retryAfter = blocked.getResponse().getHeader("Retry-After");
        assertThat(retryAfter).isNotNull();
        assertThat(Long.parseLong(retryAfter)).isBetween(1L, limits.login().windowSeconds());
        // A blocked response must not leak a token.
        assertThat(blocked.getResponse().getContentAsString()).doesNotContain("accessToken");
    }

    @Test
    void successfulLoginsAlsoCountTowardsTheLimit() throws Exception {
        String email = uniqueEmail();
        String ip = uniqueIp();
        register(email, PASSWORD, "STUDENT").andExpect(status().isCreated());

        for (int i = 1; i <= 5; i++) {
            login(email, PASSWORD, fromIp(ip)).andExpect(status().isOk());
        }
        login(email, PASSWORD, fromIp(ip)).andExpect(status().isTooManyRequests());
    }

    @Test
    void limitResetsAfterTheWindow() throws Exception {
        String email = uniqueEmail();
        String ip = uniqueIp();
        register(email, PASSWORD, "STUDENT").andExpect(status().isCreated());
        for (int i = 1; i <= 5; i++) {
            login(email, "wrong-password", fromIp(ip)).andExpect(status().isUnauthorized());
        }
        MvcResult blocked = login(email, PASSWORD, fromIp(ip)).andExpect(status().isTooManyRequests()).andReturn();

        // Wait out the window exactly as the server told us to (+ a small margin for the TTL to fire).
        long waitMillis = Long.parseLong(blocked.getResponse().getHeader("Retry-After")) * 1000 + 500;
        Thread.sleep(waitMillis);

        login(email, PASSWORD, fromIp(ip))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());
    }

    @Test
    void limitIsPerIpAndEmailNotGlobal() throws Exception {
        String email = uniqueEmail();
        String otherEmail = uniqueEmail();
        String ip = uniqueIp();
        String otherIp = uniqueIp();
        register(email, PASSWORD, "STUDENT").andExpect(status().isCreated());
        register(otherEmail, PASSWORD, "STUDENT").andExpect(status().isCreated());

        for (int i = 1; i <= 5; i++) {
            login(email, "wrong-password", fromIp(ip)).andExpect(status().isUnauthorized());
        }
        login(email, PASSWORD, fromIp(ip)).andExpect(status().isTooManyRequests());

        // Same email from another IP: not affected.
        login(email, PASSWORD, fromIp(otherIp)).andExpect(status().isOk());
        // Same IP, another account: not affected.
        login(otherEmail, PASSWORD, fromIp(ip)).andExpect(status().isOk());
    }

    @Test
    void emailCaseDoesNotLetAnAttackerDodgeTheLimit() throws Exception {
        String email = uniqueEmail();
        String ip = uniqueIp();
        register(email, PASSWORD, "STUDENT").andExpect(status().isCreated());

        // Alternating case would be a different key if the email were not normalised first.
        for (int i = 1; i <= 5; i++) {
            String variant = (i % 2 == 0) ? email.toUpperCase() : email;
            login(variant, "wrong-password", fromIp(ip)).andExpect(status().isUnauthorized());
        }
        login(email.toUpperCase(), PASSWORD, fromIp(ip)).andExpect(status().isTooManyRequests());
    }

    @Test
    void unknownEmailsAreRateLimitedToo() throws Exception {
        String ghost = uniqueEmail(); // never registered
        String ip = uniqueIp();

        for (int i = 1; i <= 5; i++) {
            login(ghost, "whatever-password", fromIp(ip)).andExpect(status().isUnauthorized());
        }
        // Throttling behaves the same for real and non-existent accounts, so it reveals nothing.
        login(ghost, "whatever-password", fromIp(ip)).andExpect(status().isTooManyRequests());
    }

    @Test
    void forgedXForwardedForHeaderCannotBypassTheLimit() throws Exception {
        String email = uniqueEmail();
        String ip = uniqueIp();
        register(email, PASSWORD, "STUDENT").andExpect(status().isCreated());

        for (int i = 1; i <= 5; i++) {
            final String spoofed = "203.0.113." + i;
            login(email, "wrong-password", request -> {
                request.setRemoteAddr(ip);
                request.addHeader("X-Forwarded-For", spoofed);
                return request;
            }).andExpect(status().isUnauthorized());
        }
        login(email, PASSWORD, request -> {
            request.setRemoteAddr(ip);
            request.addHeader("X-Forwarded-For", "203.0.113.99");
            return request;
        }).andExpect(status().isTooManyRequests());
    }
}
