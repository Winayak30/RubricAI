package com.rubricai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

class AuthApiTest extends AbstractAuthTest {

    @Autowired
    private JdbcTemplate jdbc;

    // ---------------------------------------------------------------- register

    @Test
    void registerSucceedsWith201AndNoPasswordData() throws Exception {
        String email = uniqueEmail();

        register(email, PASSWORD, "STUDENT")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("STUDENT"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.password_hash").doesNotExist());

        // Stored as a BCrypt hash, never as the plain password.
        String stored = jdbc.queryForObject("select password_hash from users where email = ?", String.class, email);
        assertThat(stored).startsWith("$2").isNotEqualTo(PASSWORD);
    }

    @Test
    void registerLowercasesTheEmailBeforeSaving() throws Exception {
        String raw = "Mixed.Case-" + System.nanoTime() + "@Example.COM";
        String expected = raw.toLowerCase();

        register(raw, PASSWORD, "TEACHER")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(expected));

        Integer exact = jdbc.queryForObject("select count(*) from users where email = ?", Integer.class, expected);
        assertThat(exact).isEqualTo(1);
    }

    @Test
    void registerWithExistingEmailReturns409() throws Exception {
        String email = uniqueEmail();
        register(email, PASSWORD, "STUDENT").andExpect(status().isCreated());

        register(email, "another-password", "STUDENT")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    void duplicateEmailIsDetectedRegardlessOfCase() throws Exception {
        String email = uniqueEmail();
        register(email, PASSWORD, "STUDENT").andExpect(status().isCreated());

        register(email.toUpperCase(), PASSWORD, "TEACHER").andExpect(status().isConflict());
    }

    @Test
    void shortPasswordReturns400AndCreatesNoUser() throws Exception {
        String email = uniqueEmail();

        register(email, "1234567", "STUDENT") // 7 characters, one short
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[*].field").value(hasItem("password")));

        Integer count = jdbc.queryForObject("select count(*) from users where email = ?", Integer.class, email);
        assertThat(count).isZero();
    }

    @Test
    void passwordOfExactlyEightCharactersIsAccepted() throws Exception {
        register(uniqueEmail(), "12345678", "STUDENT").andExpect(status().isCreated());
    }

    @Test
    void passwordLongerThan72BytesIsRejectedBecauseBcryptWouldIgnoreTheRest() throws Exception {
        register(uniqueEmail(), "a".repeat(73), "STUDENT")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field").value(hasItem("password")));
        // 40 two-byte characters = 40 chars but 80 bytes, so a character-count rule alone would miss it.
        register(uniqueEmail(), "é".repeat(40), "STUDENT").andExpect(status().isBadRequest());
        register(uniqueEmail(), "a".repeat(72), "STUDENT").andExpect(status().isCreated());
    }

    @Test
    void invalidEmailReturns400() throws Exception {
        register("not-an-email", PASSWORD, "STUDENT")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field").value(hasItem("email")));
    }

    @Test
    void emailWithSurroundingWhitespaceIsRejectedNotSilentlyAltered() throws Exception {
        register(" " + uniqueEmail(), PASSWORD, "STUDENT")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field").value(hasItem("email")));
    }

    @Test
    void missingOrUnknownRoleReturns400() throws Exception {
        register(uniqueEmail(), PASSWORD, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field").value(hasItem("role")));
        register(uniqueEmail(), PASSWORD, "ADMIN").andExpect(status().isBadRequest());
    }

    @Test
    void emptyBodyReturns400() throws Exception {
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    // ------------------------------------------------------------------- login

    @Test
    void loginReturnsJwtExpiryAndRole() throws Exception {
        String email = uniqueEmail();
        register(email, PASSWORD, "TEACHER").andExpect(status().isCreated());
        Instant before = Instant.now();

        ResultActions result = login(email, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.role").value("TEACHER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        JsonNode body = json(result);
        Instant expiresAt = Instant.parse(body.get("expiresAt").asText());
        // The test profile sets a 5 minute TTL.
        assertThat(expiresAt).isBetween(before.plusSeconds(4 * 60), Instant.now().plusSeconds(5 * 60 + 2));
        assertThat(body.get("accessToken").asText().split("\\.")).hasSize(3);
    }

    @Test
    void loginWorksRegardlessOfEmailCase() throws Exception {
        String email = uniqueEmail();
        register(email, PASSWORD, "STUDENT").andExpect(status().isCreated());

        login(email.toUpperCase(), PASSWORD).andExpect(status().isOk());
    }

    @Test
    void issuedTokenIsAcceptedOnAProtectedEndpoint() throws Exception {
        String token = registerAndLogin("STUDENT");

        mockMvc.perform(get("/api/test/whoami").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("STUDENT"));
    }

    @Test
    void wrongPasswordReturns401() throws Exception {
        String email = uniqueEmail();
        register(email, PASSWORD, "STUDENT").andExpect(status().isCreated());

        login(email, "definitely-wrong")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.message").value("Invalid email or password"));
    }

    @Test
    void unknownEmailReturnsTheSame401AsWrongPassword() throws Exception {
        String knownEmail = uniqueEmail();
        register(knownEmail, PASSWORD, "STUDENT").andExpect(status().isCreated());

        JsonNode wrongPassword = json(login(knownEmail, "definitely-wrong").andExpect(status().isUnauthorized()));
        JsonNode unknownEmail = json(login(uniqueEmail(), "definitely-wrong").andExpect(status().isUnauthorized()));

        // Everything a caller could use to tell the two cases apart must match: same fields, same status,
        // code and message. Only per-request values (timestamp, trace id) may differ.
        assertThat(unknownEmail.get("status")).isEqualTo(wrongPassword.get("status"));
        assertThat(unknownEmail.get("code")).isEqualTo(wrongPassword.get("code"));
        assertThat(unknownEmail.get("message")).isEqualTo(wrongPassword.get("message"));
        assertThat(unknownEmail.get("path")).isEqualTo(wrongPassword.get("path"));
        assertThat(unknownEmail.get("fieldErrors")).isEqualTo(wrongPassword.get("fieldErrors"));
        assertThat(fieldNames(unknownEmail)).containsExactlyInAnyOrderElementsOf(fieldNames(wrongPassword));
    }

    @Test
    void loginWithMissingPasswordReturns400() throws Exception {
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + uniqueEmail() + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field").value(hasItem("password")));
    }

    // ----------------------------------------------------- no hash in any response

    @Test
    void passwordHashNeverAppearsInAnyResponse() throws Exception {
        String email = uniqueEmail();
        List<String> bodies = new ArrayList<>();

        bodies.add(body(register(email, PASSWORD, "TEACHER")));                       // 201
        String hash = jdbc.queryForObject("select password_hash from users where email = ?", String.class, email);
        bodies.add(body(register(email, PASSWORD, "TEACHER")));                       // 409
        bodies.add(body(register(uniqueEmail(), "short", "TEACHER")));                // 400
        ResultActions ok = login(email, PASSWORD);                                    // 200
        bodies.add(body(ok));
        String token = json(ok).get("accessToken").asText();
        bodies.add(body(login(email, "wrong-password")));                             // 401
        bodies.add(body(login(uniqueEmail(), "wrong-password")));                     // 401
        bodies.add(body(mockMvc.perform(get("/api/test/whoami")                       // 200
                .header("Authorization", "Bearer " + token))));
        bodies.add(body(mockMvc.perform(get("/api/test/student-only")                 // 403
                .header("Authorization", "Bearer " + token))));
        bodies.add(body(mockMvc.perform(get("/api/test/whoami"))));                   // 401, no token

        assertThat(hash).startsWith("$2");
        assertThat(bodies).hasSize(9).allSatisfy(b -> assertThat(b)
                .doesNotContain(hash)
                .doesNotContain("$2a$").doesNotContain("$2b$").doesNotContain("$2y$")
                .doesNotContainIgnoringCase("passwordHash")
                .doesNotContainIgnoringCase("password_hash")
                .doesNotContain(PASSWORD));
    }

    private static String body(ResultActions actions) throws Exception {
        return actions.andReturn().getResponse().getContentAsString();
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
