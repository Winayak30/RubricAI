package com.rubricai.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.autoconfigure.validation.ValidationAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Startup validation of the properties classes. No Spring Boot app or containers needed. */
class PropertiesValidationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    ConfigurationPropertiesAutoConfiguration.class, ValidationAutoConfiguration.class))
            .withUserConfiguration(Props.class);

    @EnableConfigurationProperties({
            JwtProperties.class,
            ScoringProperties.class,
            CorsProperties.class,
            RateLimitProperties.class,
            SubmissionProperties.class,
            StreamProperties.class,
            ReconcilerProperties.class,
            WorkerProperties.class,
            InjectionProperties.class
    })
    static class Props {
    }

    private static final String[] VALID = {
            "rubricai.jwt.secret=0123456789012345678901234567890123",
            "rubricai.jwt.ttl-minutes=60",
            "rubricai.scoring.confidence-threshold=0.65",
            "rubricai.scoring.gap-threshold=0.35",
            "rubricai.scoring.signal-weights=semantic=0.67,keyword=0.33",
            "rubricai.cors.allowed-origin=http://localhost:5173",
            "rubricai.rate-limit.login.max-attempts=5",
            "rubricai.rate-limit.login.window-seconds=60",
            "rubricai.rate-limit.submission.max-attempts=10",
            "rubricai.rate-limit.submission.window-seconds=60",
            "rubricai.submission.max-answer-length=10000",
            "rubricai.stream.job-stream=eval.jobs",
            "rubricai.stream.dlq-stream=eval.dlq",
            "rubricai.stream.consumer-group=eval-workers",
            "rubricai.stream.max-len=10000",
            "rubricai.stream.dlq-max-len=10000",
            "rubricai.reconciler.scheduler-enabled=true",
            "rubricai.reconciler.age-threshold-seconds=30",
            "rubricai.reconciler.fixed-delay-ms=10000",
            "rubricai.worker.enabled=true",
            "rubricai.worker.consumer-name=",
            "rubricai.worker.batch-size=10",
            "rubricai.worker.block-timeout-ms=2000",
            "rubricai.worker.pool-size=4",
            "rubricai.worker.max-attempts=3",
            "rubricai.worker.backoff-base-ms=2000",
            "rubricai.worker.backoff-cap-ms=60000",
            "rubricai.worker.reclaim-interval-ms=1000",
            "rubricai.worker.orphan-idle-ms=120000",
            "rubricai.injection.patterns[0]=ignore previous instructions"
    };

    @Test
    void validConfigurationStarts() {
        runner.withPropertyValues(VALID).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            ScoringProperties scoring = ctx.getBean(ScoringProperties.class);
            assertThat(scoring.weights().semantic()).isEqualByComparingTo("0.67");
            assertThat(scoring.weights().keyword()).isEqualByComparingTo("0.33");
            assertThat(scoring.gapThreshold()).isEqualTo(0.35);

            SubmissionProperties submission = ctx.getBean(SubmissionProperties.class);
            assertThat(submission.maxAnswerLength()).isEqualTo(10000);

            StreamProperties stream = ctx.getBean(StreamProperties.class);
            assertThat(stream.jobStream()).isEqualTo("eval.jobs");
            assertThat(stream.dlqStream()).isEqualTo("eval.dlq");
            assertThat(stream.consumerGroup()).isEqualTo("eval-workers");
            assertThat(stream.maxLen()).isEqualTo(10000);
            assertThat(stream.dlqMaxLen()).isEqualTo(10000);

            ReconcilerProperties reconciler = ctx.getBean(ReconcilerProperties.class);
            assertThat(reconciler.schedulerEnabled()).isTrue();
            assertThat(reconciler.ageThresholdSeconds()).isEqualTo(30);
            assertThat(reconciler.fixedDelayMs()).isEqualTo(10000);

            WorkerProperties worker = ctx.getBean(WorkerProperties.class);
            assertThat(worker.enabled()).isTrue();
            assertThat(worker.consumerName()).contains("-");
            assertThat(worker.maxAttempts()).isEqualTo(3);
            assertThat(worker.backoffBaseMs()).isEqualTo(2000);
            assertThat(worker.orphanIdleMs()).isEqualTo(120000);
        });
    }

    // The 32-character minimum for JWT_SECRET is enforced by JwtSecretStartupCheck (see JwtServiceTest),
    // not here, because that check must be skipped under the test profile.

    @Test
    void wildcardCorsOriginFailsStartup() {
        runner.withPropertyValues(VALID).withPropertyValues("rubricai.cors.allowed-origin=*")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void corsOriginTrailingSlashIsRemoved() {
        runner.withPropertyValues(VALID).withPropertyValues("rubricai.cors.allowed-origin=http://localhost:5173/")
                .run(ctx -> assertThat(ctx.getBean(CorsProperties.class).allowedOrigin())
                        .isEqualTo("http://localhost:5173"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1"})
    void nonPositiveRateLimitValuesFailStartup(String value) {
        runner.withPropertyValues(VALID).withPropertyValues("rubricai.rate-limit.login.max-attempts=" + value)
                .run(ctx -> assertThat(ctx).hasFailed());
        runner.withPropertyValues(VALID).withPropertyValues("rubricai.rate-limit.login.window-seconds=" + value)
                .run(ctx -> assertThat(ctx).hasFailed());
        runner.withPropertyValues(VALID).withPropertyValues("rubricai.rate-limit.submission.max-attempts=" + value)
                .run(ctx -> assertThat(ctx).hasFailed());
        runner.withPropertyValues(VALID).withPropertyValues("rubricai.rate-limit.submission.window-seconds=" + value)
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void blankJwtSecretFailsStartup() {
        runner.withPropertyValues(VALID).withPropertyValues("rubricai.jwt.secret=")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void zeroJwtTtlFailsStartup() {
        runner.withPropertyValues(VALID).withPropertyValues("rubricai.jwt.ttl-minutes=0")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.1", "1.1"})
    void gapThresholdOutsideZeroToOneFailsStartup(String value) {
        runner.withPropertyValues(VALID).withPropertyValues("rubricai.scoring.gap-threshold=" + value)
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.1", "1.1"})
    void confidenceThresholdOutsideZeroToOneFailsStartup(String value) {
        runner.withPropertyValues(VALID).withPropertyValues("rubricai.scoring.confidence-threshold=" + value)
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "semantic=0.5,keyword=0.4",      // does not sum to 1
            "semantic=1.2,keyword=-0.2",     // negative weight
            "semantic=0.67",                 // missing key
            "semantic=0.67,keyword=0.33,x=0", // unknown key
            "semantic=0.5,semantic=0.5",     // duplicate key
            "semantic=abc,keyword=0.33",     // not a number
            "0.67,0.33",                     // not name=value
    })
    void badSignalWeightsFailStartup(String weights) {
        runner.withPropertyValues(VALID).withPropertyValues("rubricai.scoring.signal-weights=" + weights)
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void signalWeightsParserRejectsBlankAndAcceptsSpacesAndCase() {
        assertThatThrownBy(() -> SignalWeights.parse(" ")).isInstanceOf(IllegalArgumentException.class);
        SignalWeights w = SignalWeights.parse(" Semantic = 0.5 , KEYWORD=0.5 ");
        assertThat(w.semantic()).isEqualByComparingTo(new BigDecimal("0.5"));
        assertThat(w.keyword()).isEqualByComparingTo(new BigDecimal("0.5"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "rubricai.stream.dlq-stream=",
            "rubricai.stream.consumer-group=",
            "rubricai.stream.max-len=0",
            "rubricai.stream.dlq-max-len=0",
            "rubricai.worker.batch-size=0",
            "rubricai.worker.block-timeout-ms=0",
            "rubricai.worker.pool-size=0",
            "rubricai.worker.max-attempts=0",
            "rubricai.worker.backoff-base-ms=0",
            "rubricai.worker.backoff-cap-ms=0",
            "rubricai.worker.reclaim-interval-ms=49",
            "rubricai.worker.orphan-idle-ms=0"
    })
    void invalidStreamOrWorkerPropertiesFailStartup(String override) {
        runner.withPropertyValues(VALID).withPropertyValues(override)
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void invalidInjectionRegexFailsStartup() {
        runner.withPropertyValues(VALID)
                .withPropertyValues("rubricai.injection.patterns[0]=[unclosed-regex")
                .run(ctx -> assertThat(ctx).hasFailed());
    }
}
