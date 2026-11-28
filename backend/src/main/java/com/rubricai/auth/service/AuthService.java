package com.rubricai.auth.service;

import com.rubricai.auth.dto.CurrentUserResponse;
import com.rubricai.auth.dto.LoginRequest;
import com.rubricai.auth.dto.LoginResponse;
import com.rubricai.auth.dto.RegisterRequest;
import com.rubricai.auth.dto.RegisterResponse;
import com.rubricai.auth.security.AuthenticatedUser;
import com.rubricai.auth.security.IssuedToken;
import com.rubricai.auth.security.JwtService;
import com.rubricai.auth.user.User;
import com.rubricai.auth.user.UserRepository;
import com.rubricai.common.config.RateLimitProperties;
import com.rubricai.common.error.ConflictException;
import com.rubricai.common.error.NotFoundException;
import com.rubricai.common.ratelimit.RateLimitExceededException;
import com.rubricai.common.ratelimit.RateLimitResult;
import com.rubricai.common.ratelimit.RedisRateLimiter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RedisRateLimiter rateLimiter;
    private final RateLimitProperties rateLimits;
    private final Clock clock;

    /**
     * A real BCrypt hash of a throwaway password. When the email is unknown we still run a full BCrypt
     * comparison against this, so "unknown email" takes as long as "wrong password". Without it, an
     * attacker could tell the two apart by response time, defeating the identical 401 message.
     */
    private final String dummyHash;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, JwtService jwtService,
                       RedisRateLimiter rateLimiter, RateLimitProperties rateLimits, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.rateLimiter = rateLimiter;
        this.rateLimits = rateLimits;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode("timing-equaliser-not-a-real-password");
    }

    @Transactional
    public RegisterResponse register(RegisterRequest request) {
        String email = normalizeEmail(request.email());
        if (users.existsByNormalizedEmail(email)) {
            throw new ConflictException("An account with this email already exists");
        }
        User user = new User(email, passwordEncoder.encode(request.password()), request.role(), clock.instant());
        try {
            // saveAndFlush so a duplicate surfaces here and not later at commit.
            user = users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // Two simultaneous registrations passed the exists-check above. The unique index on
            // lower(email) lets only one win; the loser gets the same 409 as a sequential duplicate.
            throw new ConflictException("An account with this email already exists");
        }
        return new RegisterResponse(user.getId(), user.getEmail(), user.getRole(), user.getCreatedAt());
    }

    /**
     * Not transactional on purpose: BCrypt takes ~100 ms and a database connection should not be held for that.
     */
    public LoginResponse login(LoginRequest request, String clientIp) {
        String email = normalizeEmail(request.email());

        // Rate limit FIRST, before touching the database or BCrypt. This protects the expensive path and
        // counts every attempt, successful or not, for this client IP + email.
        RateLimitProperties.Rule rule = rateLimits.login();
        RateLimitResult limit = rateLimiter.tryAcquire(rateLimitKey(clientIp, email), rule.maxAttempts(), rule.window());
        if (!limit.allowed()) {
            throw new RateLimitExceededException(limit.retryAfterSeconds());
        }

        Optional<User> user = users.findByNormalizedEmail(email);
        // Always run exactly one BCrypt comparison, against the real hash or the dummy one.
        String hashToCheck = user.map(User::getPasswordHash).orElse(dummyHash);
        boolean passwordMatches = passwordEncoder.matches(request.password(), hashToCheck);
        if (user.isEmpty() || !passwordMatches) {
            throw new InvalidCredentialsException();
        }

        IssuedToken token = jwtService.issue(user.get().getId(), user.get().getRole());
        return new LoginResponse(token.token(), "Bearer", token.expiresAt(), user.get().getRole());
    }

    @Transactional(readOnly = true)
    public CurrentUserResponse currentUser(AuthenticatedUser caller) {
        User user = users.findById(caller.id())
                .orElseThrow(() -> new NotFoundException("User not found"));
        return new CurrentUserResponse(user.getId(), user.getEmail(), user.getRole());
    }

    /**
     * Emails are stored and compared lower-cased, so "Bob@X.com" and "bob@x.com" are one account.
     * Locale.ROOT avoids locale quirks such as the Turkish dotless i. Whitespace is not trimmed here:
     * request validation already rejects an email with surrounding spaces.
     */
    static String normalizeEmail(String email) {
        return email.toLowerCase(Locale.ROOT);
    }

    /**
     * Redis key for the login limiter: client IP + email. Keying on both means an attacker guessing one
     * account's password from one address is stopped, while other users, and the account owner on a
     * different address, are not affected.
     *
     * <p>The email is hashed so no personal data sits in Redis keys and the key length is bounded.
     */
    private static String rateLimitKey(String clientIp, String normalizedEmail) {
        return "rl:login:" + clientIp + ":" + sha256Hex(normalizedEmail);
    }

    private static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", e); // cannot happen
        }
    }
}
