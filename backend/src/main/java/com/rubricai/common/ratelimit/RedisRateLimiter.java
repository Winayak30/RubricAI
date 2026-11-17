package com.rubricai.common.ratelimit;

import java.time.Duration;
import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/**
 * Fixed-window rate limiter backed by Redis, so the limit is shared by every backend instance.
 *
 * <p>How it works: each key is a counter. The first hit in a window creates it with a TTL equal to
 * the window, later hits increment it, and when the TTL expires Redis deletes it, which starts a
 * new window. A request is allowed while the counter is at most {@code maxAttempts}.
 *
 * <p>Fixed windows are simple and cheap, but a caller can burst up to twice the limit across a window
 * boundary (the end of one window plus the start of the next). That is acceptable for login throttling.
 *
 * <p>Every check, including denied ones, increments the counter. The TTL is only set when the window
 * starts, so a client that keeps hammering does not extend its own lockout.
 */
@Component
public class RedisRateLimiter {

    /**
     * INCR and PEXPIRE run as one Lua script so they are atomic. Done as two separate commands, a
     * crash or connection loss between them would leave a counter with no TTL, which would block that
     * caller forever. The {@code ttl < 0} branch also repairs any such key that already exists.
     * Returns {count, remaining TTL in ms}.
     */
    private static final DefaultRedisScript<List> SCRIPT = new DefaultRedisScript<>("""
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then
              redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            local ttl = redis.call('PTTL', KEYS[1])
            if ttl < 0 then
              redis.call('PEXPIRE', KEYS[1], ARGV[1])
              ttl = tonumber(ARGV[1])
            end
            return {count, ttl}
            """, List.class);

    private final StringRedisTemplate redis;

    public RedisRateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * Counts one attempt for {@code key}.
     *
     * <p>If Redis is unavailable this throws, and the request fails with a 500 (the limiter fails
     * closed). We prefer that to silently dropping brute-force protection.
     */
    @SuppressWarnings("unchecked")
    public RateLimitResult tryAcquire(String key, int maxAttempts, Duration window) {
        List<Long> result = redis.execute(SCRIPT, List.of(key), String.valueOf(window.toMillis()));
        long count = result.get(0);
        long ttlMillis = result.get(1);
        long retryAfterSeconds = Math.max(1, (ttlMillis + 999) / 1000); // round up, never 0
        return new RateLimitResult(count <= maxAttempts, retryAfterSeconds);
    }
}
