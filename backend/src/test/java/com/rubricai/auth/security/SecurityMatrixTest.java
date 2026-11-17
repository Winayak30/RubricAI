package com.rubricai.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rubricai.auth.AbstractAuthTest;
import com.rubricai.auth.user.Role;
import com.rubricai.common.config.JwtProperties;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

/** The 401/403 matrix, against the test-only endpoints in {@link SecurityTestController}. */
class SecurityMatrixTest extends AbstractAuthTest {

    private static final String TEACHER_ONLY = "/api/test/teacher-only";
    private static final String STUDENT_ONLY = "/api/test/student-only";

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JwtProperties jwtProperties;

    // ------------------------------------------------------------- 401: no / bad token

    @Test
    void noTokenReturns401InApiErrorFormatWithTraceId() throws Exception {
        mockMvc.perform(get(TEACHER_ONLY).header("X-Trace-Id", "trace-401-test"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Trace-Id", "trace-401-test"))
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.path").value(TEACHER_ONLY))
                .andExpect(jsonPath("$.traceId").value("trace-401-test"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors").isArray());
    }

    @Test
    void everyProtectedPathWithoutATokenReturns401EvenIfItDoesNotExist() throws Exception {
        // 401 (not 404) for unknown paths, so an anonymous caller cannot map which URLs exist.
        for (String path : new String[] {TEACHER_ONLY, STUDENT_ONLY, "/api/test/whoami", "/api/exams", "/api/nope"}) {
            mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void tamperedTokenReturns401() throws Exception {
        String token = jwtService.issue(UUID.randomUUID(), Role.STUDENT).token();
        String[] parts = token.split("\\.");

        // 1) Payload swapped for a different one (privilege escalation attempt), original signature kept.
        String forgedPayload = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"sub\":\"" + UUID.randomUUID() + "\",\"role\":\"TEACHER\",\"exp\":"
                        + (Instant.now().getEpochSecond() + 3600) + "}").getBytes(StandardCharsets.UTF_8));
        String forged = parts[0] + "." + forgedPayload + "." + parts[2];
        expect401(get(TEACHER_ONLY).header("Authorization", "Bearer " + forged));

        // 2) Signature corrupted. Flip a character in the MIDDLE of the signature: the last base64
        //    character only carries padding bits, so changing it would not alter the decoded bytes.
        char[] sig = parts[2].toCharArray();
        int mid = sig.length / 2;
        sig[mid] = sig[mid] == 'A' ? 'B' : 'A';
        String badSignature = parts[0] + "." + parts[1] + "." + new String(sig);
        expect401(get("/api/test/whoami").header("Authorization", "Bearer " + badSignature));

        // 3) Signature removed entirely.
        expect401(get("/api/test/whoami").header("Authorization", "Bearer " + parts[0] + "." + parts[1] + "."));
    }

    @Test
    void tokenSignedWithADifferentSecretReturns401() throws Exception {
        SecretKey otherKey = Keys.hmacShaKeyFor(
                "a-completely-different-secret-of-sufficient-length-1234".getBytes(StandardCharsets.UTF_8));
        String foreign = Jwts.builder()
                .subject(UUID.randomUUID().toString())
                .claim("role", "TEACHER")
                .expiration(Date.from(Instant.now().plusSeconds(600)))
                .signWith(otherKey, Jwts.SIG.HS256)
                .compact();

        expect401(get(TEACHER_ONLY).header("Authorization", "Bearer " + foreign));
    }

    @Test
    void unsignedTokenWithAlgNoneReturns401() throws Exception {
        String unsigned = Jwts.builder()
                .subject(UUID.randomUUID().toString())
                .claim("role", "TEACHER")
                .expiration(Date.from(Instant.now().plusSeconds(600)))
                .compact(); // no signWith => "alg":"none"

        expect401(get(TEACHER_ONLY).header("Authorization", "Bearer " + unsigned));
    }

    @Test
    void expiredTokenReturns401() throws Exception {
        // Properly signed with the real secret, but expired a minute ago. Built by hand because
        // JwtService only issues tokens that are valid now.
        SecretKey key = Keys.hmacShaKeyFor(jwtProperties.secret().getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();
        String expired = Jwts.builder()
                .subject(UUID.randomUUID().toString())
                .claim("role", "TEACHER")
                .issuedAt(Date.from(now.minusSeconds(3600)))
                .expiration(Date.from(now.minusSeconds(60)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();

        expect401(get(TEACHER_ONLY).header("Authorization", "Bearer " + expired));
    }

    @Test
    void validSignatureButNoExpiryIsRejected() throws Exception {
        SecretKey key = Keys.hmacShaKeyFor(jwtProperties.secret().getBytes(StandardCharsets.UTF_8));
        String immortal = Jwts.builder()
                .subject(UUID.randomUUID().toString())
                .claim("role", "TEACHER")
                .signWith(key, Jwts.SIG.HS256)
                .compact();

        expect401(get(TEACHER_ONLY).header("Authorization", "Bearer " + immortal));
    }

    @Test
    void validSignatureButUnknownOrMissingRoleIsRejected() throws Exception {
        SecretKey key = Keys.hmacShaKeyFor(jwtProperties.secret().getBytes(StandardCharsets.UTF_8));
        Date exp = Date.from(Instant.now().plusSeconds(600));
        String unknownRole = Jwts.builder().subject(UUID.randomUUID().toString()).claim("role", "ADMIN")
                .expiration(exp).signWith(key, Jwts.SIG.HS256).compact();
        String noRole = Jwts.builder().subject(UUID.randomUUID().toString())
                .expiration(exp).signWith(key, Jwts.SIG.HS256).compact();

        expect401(get("/api/test/whoami").header("Authorization", "Bearer " + unknownRole));
        expect401(get("/api/test/whoami").header("Authorization", "Bearer " + noRole));
    }

    @Test
    void garbageAndMalformedAuthorizationHeadersReturn401() throws Exception {
        expect401(get("/api/test/whoami").header("Authorization", "Bearer not-a-jwt"));
        expect401(get("/api/test/whoami").header("Authorization", "Bearer "));
        expect401(get("/api/test/whoami").header("Authorization", "Bearer"));
        expect401(get("/api/test/whoami").header("Authorization", "Basic dXNlcjpwYXNz"));
        expect401(get("/api/test/whoami").header("Authorization", jwtService.issue(UUID.randomUUID(), Role.TEACHER).token())); // no "Bearer "
    }

    @Test
    void aBadTokenOnAPublicPathDoesNotBreakIt() throws Exception {
        // Public endpoints stay reachable even if the client sends a stale token.
        mockMvc.perform(get("/actuator/health").header("Authorization", "Bearer garbage"))
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ 403: wrong role

    @Test
    void studentOnATeacherEndpointReturns403InApiErrorFormat() throws Exception {
        String token = registerAndLogin("STUDENT");

        mockMvc.perform(get(TEACHER_ONLY)
                        .header("Authorization", "Bearer " + token)
                        .header("X-Trace-Id", "trace-403-test"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("X-Trace-Id", "trace-403-test"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.path").value(TEACHER_ONLY))
                .andExpect(jsonPath("$.traceId").value("trace-403-test"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors").isArray());
    }

    @Test
    void teacherOnAStudentEndpointReturns403() throws Exception {
        String token = registerAndLogin("TEACHER");

        mockMvc.perform(get(STUDENT_ONLY).header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    // ------------------------------------------------------------- 200: right role

    @Test
    void teacherReachesTeacherEndpointAndStudentReachesStudentEndpoint() throws Exception {
        String teacher = registerAndLogin("TEACHER");
        String student = registerAndLogin("STUDENT");

        mockMvc.perform(get(TEACHER_ONLY).header("Authorization", "Bearer " + teacher))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("TEACHER"));
        mockMvc.perform(get(STUDENT_ONLY).header("Authorization", "Bearer " + student))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("STUDENT"));
    }

    @Test
    void roleAndUserIdInTheTokenMatchTheRegisteredUser() throws Exception {
        String email = uniqueEmail();
        String id = json(register(email, PASSWORD, "TEACHER")).get("id").asText();
        String token = json(login(email, PASSWORD)).get("accessToken").asText();

        mockMvc.perform(get("/api/test/whoami").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.userId").value(id))
                .andExpect(jsonPath("$.role").value("TEACHER"));
    }

    // ------------------------------------------------------------------------ CORS

    @Test
    void corsAllowsOnlyTheConfiguredFrontendOrigin() throws Exception {
        mockMvc.perform(options("/api/auth/login")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));

        mockMvc.perform(options("/api/auth/login")
                        .header("Origin", "http://evil.example.com")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Access-Control-Allow-Origin", not("http://evil.example.com")));
    }

    @Test
    void errorResponsesFromTheFilterChainExposeTraceIdToAllowedOrigin() throws Exception {
        ResultActions result = mockMvc.perform(get(TEACHER_ONLY).header("Origin", "http://localhost:5173"));
        result.andExpect(status().isUnauthorized())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
        assertThat(result.andReturn().getResponse().getHeader("Access-Control-Expose-Headers"))
                .contains("X-Trace-Id");
    }

    private void expect401(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        mockMvc.perform(request)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }
}
