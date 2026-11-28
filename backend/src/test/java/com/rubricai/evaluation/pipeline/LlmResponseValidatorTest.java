package com.rubricai.evaluation.pipeline;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rubricai.evaluation.pipeline.LlmResponseValidator.ValidationResult;
import com.rubricai.exam.rubric.RubricCriterion;
import com.rubricai.llm.LlmResult;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LlmResponseValidatorTest {

    private final LlmResponseValidator validator = new LlmResponseValidator(new ObjectMapper());
    private UUID c1Id;
    private UUID c2Id;
    private List<RubricCriterion> criteria;

    @BeforeEach
    void setup() throws Exception {
        UUID qId = UUID.randomUUID();
        RubricCriterion c1 = new RubricCriterion(qId, "First", new BigDecimal("6.0"), 1, Instant.now());
        RubricCriterion c2 = new RubricCriterion(qId, "Second", new BigDecimal("4.0"), 2, Instant.now());
        c1Id = UUID.randomUUID();
        c2Id = UUID.randomUUID();
        setId(c1, c1Id);
        setId(c2, c2Id);
        criteria = List.of(c1, c2);
    }

    @Test
    void acceptsValidJsonWithWhitespaceNormalizedQuoteAndZeroScoreNullEvidence() {
        String answer = "Plants absorb   light\nusing chlorophyll.";
        String json = """
                {
                  "criteria": [
                    {"criterionId": "%s", "score": 5.5, "justification": "Explains light absorption.", "evidence": "absorb light using chlorophyll"},
                    {"criterionId": "%s", "score": 0, "justification": "Missing output.", "evidence": null}
                  ],
                  "confidence": 0.9
                }
                """.formatted(c1Id, c2Id);

        ValidationResult result = validator.validate(new LlmResult(json), answer, criteria);
        assertThat(result.isFullyValid()).isTrue();
        assertThat(result.hasHardErrors()).isFalse();
        assertThat(result.response().unverifiedCriteriaCount()).isZero();
        assertThat(result.response().criteria().get(0).score()).isEqualByComparingTo("5.5");
        assertThat(result.response().criteria().get(1).evidence()).isNull();
    }

    @Test
    void rejectsNonJsonAndMissingExtraDuplicateCriteriaAndBadScores() {
        assertThat(validator.validate(new LlmResult("{bad"), "ans", criteria).hasHardErrors()).isTrue();
        assertThat(validator.validate(new LlmResult("[]"), "ans", criteria).hasHardErrors()).isTrue();

        // Missing c2
        String missing = """
                {"criteria":[{"criterionId":"%s","score":4,"justification":"ok","evidence":"ans"}],"confidence":0.8}
                """.formatted(c1Id);
        assertThat(validator.validate(new LlmResult(missing), "ans", criteria).hasHardErrors()).isTrue();

        // Duplicate c1
        String dup = """
                {"criteria":[
                  {"criterionId":"%s","score":4,"justification":"ok","evidence":"ans"},
                  {"criterionId":"%s","score":2,"justification":"ok","evidence":"ans"}
                ],"confidence":0.8}
                """.formatted(c1Id, c1Id);
        assertThat(validator.validate(new LlmResult(dup), "ans", criteria).hasHardErrors()).isTrue();

        // Unknown criterion
        String unknown = """
                {"criteria":[
                  {"criterionId":"%s","score":4,"justification":"ok","evidence":"ans"},
                  {"criterionId":"%s","score":2,"justification":"ok","evidence":"ans"},
                  {"criterionId":"%s","score":1,"justification":"ok","evidence":"ans"}
                ],"confidence":0.8}
                """.formatted(c1Id, c2Id, UUID.randomUUID());
        assertThat(validator.validate(new LlmResult(unknown), "ans", criteria).hasHardErrors()).isTrue();

        // Score above max (no silent clamping!)
        String aboveMax = """
                {"criteria":[
                  {"criterionId":"%s","score":6.5,"justification":"ok","evidence":"ans"},
                  {"criterionId":"%s","score":2,"justification":"ok","evidence":"ans"}
                ],"confidence":0.8}
                """.formatted(c1Id, c2Id);
        assertThat(validator.validate(new LlmResult(aboveMax), "ans", criteria).hasHardErrors()).isTrue();

        // Non-0.5 step
        String badStep = """
                {"criteria":[
                  {"criterionId":"%s","score":3.3,"justification":"ok","evidence":"ans"},
                  {"criterionId":"%s","score":2,"justification":"ok","evidence":"ans"}
                ],"confidence":0.8}
                """.formatted(c1Id, c2Id);
        assertThat(validator.validate(new LlmResult(badStep), "ans", criteria).hasHardErrors()).isTrue();

        // Out-of-range confidence
        String badConf = """
                {"criteria":[
                  {"criterionId":"%s","score":3,"justification":"ok","evidence":"ans"},
                  {"criterionId":"%s","score":2,"justification":"ok","evidence":"ans"}
                ],"confidence":1.2}
                """.formatted(c1Id, c2Id);
        assertThat(validator.validate(new LlmResult(badConf), "ans", criteria).hasHardErrors()).isTrue();

        // Blank justification
        String blankJust = """
                {"criteria":[
                  {"criterionId":"%s","score":3,"justification":"   ","evidence":"ans"},
                  {"criterionId":"%s","score":2,"justification":"ok","evidence":"ans"}
                ],"confidence":0.8}
                """.formatted(c1Id, c2Id);
        assertThat(validator.validate(new LlmResult(blankJust), "ans", criteria).hasHardErrors()).isTrue();
    }

    @Test
    void unverifiableEvidenceSoftensWithoutHardFailure() {
        String answer = "Plants turn light into glucose.";
        String json = """
                {"criteria":[
                  {"criterionId":"%s","score":4.0,"justification":"Good","evidence":"fabricated quote not in text"},
                  {"criterionId":"%s","score":2.0,"justification":"Partial","evidence":"light into glucose"}
                ],"confidence":0.9}
                """.formatted(c1Id, c2Id);

        ValidationResult result = validator.validate(new LlmResult(json), answer, criteria);
        assertThat(result.hasHardErrors()).isFalse();
        assertThat(result.isFullyValid()).isFalse();
        assertThat(result.evidenceErrors()).hasSize(1);
        assertThat(result.response().unverifiedCriteriaCount()).isEqualTo(1);
        assertThat(result.response().criteria().get(0).score()).isEqualByComparingTo("4.0");
        assertThat(result.response().criteria().get(0).evidence()).isNull();
        assertThat(result.response().criteria().get(1).evidence()).isEqualTo("light into glucose");
    }

    private static void setId(Object target, UUID id) throws Exception {
        Field f = target.getClass().getDeclaredField("id");
        f.setAccessible(true);
        f.set(target, id);
    }
}
