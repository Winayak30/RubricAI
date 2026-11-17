package com.rubricai.auth.security;

import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Test-only endpoints so the 401/403 matrix can be exercised before real teacher and student
 * endpoints exist. Lives in src/test, so it is never part of the packaged application, and is also
 * restricted to the {@code test} profile.
 *
 * <p>Public on purpose: method security wraps this class in a proxy, and public methods are the
 * safest thing to proxy.
 */
@RestController
@Profile("test")
@RequestMapping("/api/test")
public class SecurityTestController {

    @GetMapping("/teacher-only")
    @PreAuthorize("hasRole('TEACHER')")
    public Map<String, Object> teacherOnly(@AuthenticationPrincipal AuthenticatedUser user) {
        return Map.of("userId", user.id().toString(), "role", user.role().name());
    }

    @GetMapping("/student-only")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> studentOnly(@AuthenticationPrincipal AuthenticatedUser user) {
        return Map.of("userId", user.id().toString(), "role", user.role().name());
    }

    /** Any authenticated user. Proves a valid token works for either role. */
    @GetMapping("/whoami")
    public Map<String, Object> whoAmI(@AuthenticationPrincipal AuthenticatedUser user) {
        return Map.of("userId", user.id().toString(), "role", user.role().name());
    }
}
