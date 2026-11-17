package com.rubricai.common.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import com.rubricai.AbstractIntegrationTest;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

/** The limiter on its own, against a real Redis container. */
class RedisRateLimiterTest extends AbstractIntegrationTest {

    @Autowired
    private RedisRateLimiter limiter;

    @Autowired
    private StringRedisTemplate redis;

    private static String key() {
        return "rl:test:" + UUID.randomUUID();
    }

    @Test
    void allowsUpToTheLimitThenBlocks() {
        String key = key();
        for (int i = 1; i <= 3; i++) {
            assertThat(limiter.tryAcquire(key, 3, Duration.ofSeconds(30)).allowed()).as("attempt %d", i).isTrue();
        }
        RateLimitResult fourth = limiter.tryAcquire(key, 3, Duration.ofSeconds(30));
        assertThat(fourth.allowed()).isFalse();
        assertThat(fourth.retryAfterSeconds()).isBetween(1L, 30L);
    }

    @Test
    void differentKeysHaveIndependentCounters() {
        String a = key();
        String b = key();
        limiter.tryAcquire(a, 1, Duration.ofSeconds(30));
        assertThat(limiter.tryAcquire(a, 1, Duration.ofSeconds(30)).allowed()).isFalse();
        assertThat(limiter.tryAcquire(b, 1, Duration.ofSeconds(30)).allowed()).isTrue();
    }

    @Test
    void counterExpiresAndTheWindowStartsAgain() throws Exception {
        String key = key();
        limiter.tryAcquire(key, 1, Duration.ofSeconds(1));
        assertThat(limiter.tryAcquire(key, 1, Duration.ofSeconds(1)).allowed()).isFalse();

        Thread.sleep(1300);

        assertThat(limiter.tryAcquire(key, 1, Duration.ofSeconds(1)).allowed()).isTrue();
    }

    @Test
    void blockedAttemptsDoNotExtendTheWindow() throws Exception {
        String key = key();
        limiter.tryAcquire(key, 1, Duration.ofSeconds(2));
        Thread.sleep(1000);
        // Hammering while blocked must not push the reset further away.
        for (int i = 0; i < 5; i++) {
            limiter.tryAcquire(key, 1, Duration.ofSeconds(2));
        }
        Long ttl = redis.getExpire(key, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertThat(ttl).isLessThan(1100L);
    }

    @Test
    void everyKeyAlwaysGetsAnExpiryEvenIfItWasCreatedWithoutOne() {
        String key = key();
        // Simulates the failure the Lua script guards against: a counter that exists with no TTL.
        redis.opsForValue().set(key, "5");
        assertThat(redis.getExpire(key)).isEqualTo(-1L);

        RateLimitResult result = limiter.tryAcquire(key, 3, Duration.ofSeconds(30));

        assertThat(result.allowed()).isFalse(); // count was already past the limit
        assertThat(redis.getExpire(key)).isPositive(); // and the stuck key now has a TTL, so it self-heals
    }

    @Test
    void concurrentCallersNeverExceedTheLimit() throws Exception {
        String key = key();
        int threads = 20;
        int limit = 7;
        var pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
        var start = new java.util.concurrent.CountDownLatch(1);
        var allowed = new java.util.concurrent.atomic.AtomicInteger();
        var futures = new java.util.ArrayList<java.util.concurrent.Future<?>>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                if (limiter.tryAcquire(key, limit, Duration.ofSeconds(30)).allowed()) {
                    allowed.incrementAndGet();
                }
                return null;
            }));
        }
        start.countDown();
        for (var f : futures) {
            f.get();
        }
        pool.shutdown();

        assertThat(allowed.get()).isEqualTo(limit);
    }
}
