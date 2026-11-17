package com.rubricai.llm.mock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rubricai.llm.EvaluationContext;
import com.rubricai.llm.EvaluationContext.Criterion;
import com.rubricai.llm.LlmRequest;
import com.rubricai.llm.PermanentLlmException;
import com.rubricai.llm.TransientLlmException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Plain unit tests: no Spring, no containers, no network. */
class MockLlmClientTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final MockLlmClient client = new MockLlmClient(mapper);

    private static final Criterion LIGHT = new Criterion(UUID.fromString("00000000-0000-0000-0000-000000000001"),
            "Mentions chlorophyll absorbing light", new BigDecimal("4"));
    private static final Criterion GLUCOSE = new Criterion(UUID.fromString("00000000-0000-0000-0000-000000000002"),
            "States that glucose is produced", new BigDecimal("2"));
    private static final List<Criterion> RUBRIC = List.of(LIGHT, GLUCOSE);

    private static final String GOOD_ANSWER =
            "Plants need water. Chlorophyll absorbing light starts the process.\n"
                    + "Glucose is produced and oxygen is released.";

    private LlmRequest request(String answer) {
        return request(RUBRIC, answer);
    }

    private LlmRequest request(List<Criterion> criteria, String answer) {
        return new LlmRequest("system", "user",
                new EvaluationContext("Explain photosynthesis", criteria, answer));
    }

    private JsonNode evaluate(String answer) throws Exception {
        return mapper.readTree(client.evaluate(request(answer)).rawOutput());
    }

    private static JsonNode criterion(JsonNode root, Criterion c) {
        for (JsonNode node : root.get("criteria")) {
            if (node.get("criterionId").asText().equals(c.id().toString())) {
                return node;
            }
        }
        throw new AssertionError("criterion missing from output: " + c.id());
    }

    // ---- output shape and scoring ----------------------------------------------------------------

    @Test
    void returnsTheAgreedJsonShape() throws Exception {
        JsonNode root = evaluate(GOOD_ANSWER);

        assertThat(root.fieldNames()).toIterable().containsExactlyInAnyOrder("criteria", "confidence");
        assertThat(root.get("criteria")).hasSize(2);
        for (JsonNode node : root.get("criteria")) {
            assertThat(node.fieldNames()).toIterable()
                    .containsExactlyInAnyOrder("criterionId", "score", "justification", "evidence");
            assertThat(node.get("score").isNumber()).isTrue();
            assertThat(node.get("justification").asText()).isNotBlank();
        }
        assertThat(root.get("confidence").asDouble()).isEqualTo(0.85);
    }

    @Test
    void isDeterministic() {
        assertThat(client.evaluate(request(GOOD_ANSWER)).rawOutput())
                .isEqualTo(client.evaluate(request(GOOD_ANSWER)).rawOutput());
    }

    @Test
    void fullOverlapGivesTheMaximum() throws Exception {
        JsonNode root = evaluate(GOOD_ANSWER);
        assertThat(criterion(root, LIGHT).get("score").asDouble()).isEqualTo(4.0);
        assertThat(criterion(root, GLUCOSE).get("score").asDouble()).isEqualTo(2.0);
    }

    @Test
    void partialOverlapIsScaledAndRoundedToHalfMarks() throws Exception {
        // Significant words of LIGHT: chlorophyll, absorbing, light ("mentions" is a stop word).
        // 1 of 3 -> 4 * 1/3 = 1.33 -> nearest 0.5 is 1.5. 2 of 3 -> 2.67 -> 2.5.
        assertThat(criterion(evaluate("Only chlorophyll here."), LIGHT).get("score").asDouble()).isEqualTo(1.5);
        assertThat(criterion(evaluate("Chlorophyll and light."), LIGHT).get("score").asDouble()).isEqualTo(2.5);
    }

    @Test
    void noOverlapGivesZeroAndNullEvidence() throws Exception {
        JsonNode node = criterion(evaluate("The Bastille fell in 1789."), LIGHT);
        assertThat(node.get("score").asDouble()).isZero();
        assertThat(node.get("evidence").isNull()).isTrue();
    }

    @Test
    void criterionWithoutSignificantWordsScoresZero() throws Exception {
        Criterion vague = new Criterion(UUID.randomUUID(), "Is it the?", new BigDecimal("3"));
        JsonNode root = mapper.readTree(client.evaluate(request(List.of(vague), "anything at all")).rawOutput());
        assertThat(root.get("criteria").get(0).get("score").asDouble()).isZero();
        assertThat(root.get("criteria").get(0).get("evidence").isNull()).isTrue();
    }

    @Test
    void scoresStayOnTheHalfMarkGridAndWithinMax() throws Exception {
        // numeric(5,1) allows maxima such as 2.3 or 0.5 that are not multiples of 0.5 or are tiny.
        for (String max : List.of("0.5", "1", "1.7", "2.3", "3", "9.9", "10")) {
            Criterion c = new Criterion(UUID.randomUUID(), "alpha beta gamma delta epsilon", new BigDecimal(max));
            for (String answer : List.of("alpha", "alpha beta", "alpha beta gamma", "alpha beta gamma delta",
                    "alpha beta gamma delta epsilon", "nothing")) {
                JsonNode root = mapper.readTree(client.evaluate(request(List.of(c), answer)).rawOutput());
                double score = root.get("criteria").get(0).get("score").asDouble();
                assertThat(score).as("max=%s answer=%s", max, answer).isBetween(0.0, c.maxMarks().doubleValue());
                assertThat(score * 2).as("max=%s answer=%s", max, answer).isEqualTo(Math.rint(score * 2));
            }
        }
    }

    @Test
    void keepsTheRubricOrderAndIds() throws Exception {
        JsonNode criteria = evaluate(GOOD_ANSWER).get("criteria");
        assertThat(criteria.get(0).get("criterionId").asText()).isEqualTo(LIGHT.id().toString());
        assertThat(criteria.get(1).get("criterionId").asText()).isEqualTo(GLUCOSE.id().toString());
    }

    // ---- evidence ---------------------------------------------------------------------------------

    @Test
    void evidenceIsAVerbatimSubstringOfTheAnswer() throws Exception {
        String longSentence = "Chlorophyll absorbing light " + "and more words ".repeat(40) + "ends here.";
        List<String> answers = List.of(
                GOOD_ANSWER,
                "Chlorophyll absorbing light.",
                "   Chlorophyll   absorbing   light   with   odd   spacing.   Glucose is produced.   ",
                "Line one is about nothing.\r\nChlorophyll absorbing light on line two!\r\nGlucose produced?",
                "Ünïcödé Chlorophyll — absorbing “light” works. Glucose, is produced.",
                longSentence,
                "chlorophyll");

        for (String answer : answers) {
            JsonNode root = evaluate(answer);
            for (JsonNode node : root.get("criteria")) {
                if (node.get("score").asDouble() > 0) {
                    assertThat(node.get("evidence").isTextual()).as("evidence for: %s", answer).isTrue();
                    assertThat(answer).contains(node.get("evidence").asText());
                    assertThat(node.get("evidence").asText()).isNotBlank();
                } else {
                    assertThat(node.get("evidence").isNull()).isTrue();
                }
            }
        }
    }

    @Test
    void evidenceIsTheBestMatchingSentenceAndIsBounded() throws Exception {
        JsonNode node = criterion(evaluate(GOOD_ANSWER), LIGHT);
        assertThat(node.get("evidence").asText()).isEqualTo("Chlorophyll absorbing light starts the process.");

        String longAnswer = "Chlorophyll absorbing light " + "x".repeat(1000);
        JsonNode longNode = criterion(evaluate(longAnswer), LIGHT);
        assertThat(longNode.get("evidence").asText().length()).isLessThanOrEqualTo(MockLlmClient.MAX_EVIDENCE_LENGTH);
        assertThat(longAnswer).contains(longNode.get("evidence").asText());
    }

    // ---- trigger markers ----------------------------------------------------------------------------

    @Test
    void failTransientMarkerThrowsTransient() {
        assertThatThrownBy(() -> client.evaluate(request("answer " + MockLlmClient.FAIL_TRANSIENT)))
                .isInstanceOf(TransientLlmException.class);
    }

    @Test
    void failPermanentMarkerThrowsPermanent() {
        assertThatThrownBy(() -> client.evaluate(request(MockLlmClient.FAIL_PERMANENT + " answer")))
                .isInstanceOf(PermanentLlmException.class);
    }

    @Test
    void failureMessagesDoNotEchoTheAnswer() {
        String secretAnswer = "SECRET-STUDENT-TEXT " + MockLlmClient.FAIL_TRANSIENT;
        assertThatThrownBy(() -> client.evaluate(request(secretAnswer)))
                .hasMessageNotContaining("SECRET-STUDENT-TEXT");
        String secretAnswer2 = "SECRET-STUDENT-TEXT " + MockLlmClient.FAIL_PERMANENT;
        assertThatThrownBy(() -> client.evaluate(request(secretAnswer2)))
                .hasMessageNotContaining("SECRET-STUDENT-TEXT");
    }

    @Test
    void transientMarkerWinsWhenSeveralMarkersArePresent() {
        assertThatThrownBy(() -> client.evaluate(request(
                MockLlmClient.FAIL_PERMANENT + MockLlmClient.FAIL_TRANSIENT + MockLlmClient.INVALID_JSON)))
                .isInstanceOf(TransientLlmException.class);
    }

    @Test
    void lowConfidenceMarkerReturnsPointThree() throws Exception {
        JsonNode root = evaluate(GOOD_ANSWER + " " + MockLlmClient.LOW_CONFIDENCE);
        assertThat(root.get("confidence").asDouble()).isEqualTo(0.3);
        // The rest is still a normal, valid grading.
        assertThat(criterion(root, LIGHT).get("score").asDouble()).isEqualTo(4.0);
    }

    @Test
    void invalidJsonMarkerReturnsNonJson() {
        String raw = client.evaluate(request("answer " + MockLlmClient.INVALID_JSON)).rawOutput();
        assertThat(raw).isNotBlank();
        assertThatThrownBy(() -> mapper.readTree(raw)).isInstanceOf(com.fasterxml.jackson.core.JsonProcessingException.class);
    }

    @Test
    void badEvidenceMarkerReturnsQuotesThatAreNotInTheAnswer() throws Exception {
        String answer = GOOD_ANSWER + " " + MockLlmClient.BAD_EVIDENCE;
        JsonNode root = evaluate(answer);
        assertThat(root.get("criteria")).hasSize(2);
        for (JsonNode node : root.get("criteria")) {
            assertThat(node.get("evidence").isTextual()).isTrue();
            assertThat(answer).doesNotContain(node.get("evidence").asText());
        }
        // The rest is still valid JSON of the usual shape.
        assertThat(root.get("confidence").asDouble()).isEqualTo(0.85);
    }

    @Test
    void badEvidenceMarkerCannotBeDefeatedByAnAnswerThatContainsTheQuote() throws Exception {
        String answer = "Mock fabricated quotation that the student never wrote " + MockLlmClient.BAD_EVIDENCE;
        for (JsonNode node : evaluate(answer).get("criteria")) {
            assertThat(answer).doesNotContain(node.get("evidence").asText());
        }
    }

    @Test
    void lowConfidenceAndBadEvidenceCombine() throws Exception {
        JsonNode root = evaluate("x " + MockLlmClient.LOW_CONFIDENCE + MockLlmClient.BAD_EVIDENCE);
        assertThat(root.get("confidence").asDouble()).isEqualTo(0.3);
        assertThat(root.get("criteria").get(0).get("evidence").isTextual()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"[[mock:unknown]]", "mock:fail-transient", "[mock:fail-transient]", "[[MOCK:FAIL-TRANSIENT]]"})
    void markersMustMatchExactly(String text) throws Exception {
        assertThat(evaluate("Chlorophyll absorbing light " + text).get("confidence").asDouble()).isEqualTo(0.85);
    }

    // ---- request/result objects -----------------------------------------------------------------------

    @Test
    void recordsDoNotPrintStudentContent() {
        LlmRequest request = new LlmRequest("sys", "user prompt with SECRET-ANSWER",
                new EvaluationContext("q", RUBRIC, "SECRET-ANSWER"));
        assertThat(request.toString()).doesNotContain("SECRET-ANSWER");
        assertThat(request.context().toString()).doesNotContain("SECRET-ANSWER");
        assertThat(client.evaluate(request).toString()).doesNotContain("Chlorophyll").doesNotContain("score");
    }
}
