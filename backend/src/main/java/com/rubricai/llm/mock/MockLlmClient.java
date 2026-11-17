package com.rubricai.llm.mock;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.rubricai.llm.EvaluationContext;
import com.rubricai.llm.EvaluationContext.Criterion;
import com.rubricai.llm.LlmClient;
import com.rubricai.llm.LlmRequest;
import com.rubricai.llm.LlmResult;
import com.rubricai.llm.PermanentLlmException;
import com.rubricai.llm.TransientLlmException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Keyless, deterministic stand-in for the grading model under the {@code mock} profile. It reads only
 * the structured {@link EvaluationContext}, never the prompt text, and returns the same JSON shape the
 * real model is asked for: {@code {"criteria":[{criterionId, score, justification, evidence}],
 * "confidence"}}. Like the real client it returns the raw string and leaves validation to ST-6.
 *
 * <p><strong>Score.</strong> Per criterion: the share of the description's significant words (3+
 * letters, not a stop word) that occur in the answer, times the criterion's max, rounded to the nearest
 * 0.5. <strong>Evidence.</strong> The answer's sentence containing the most of those words, copied
 * verbatim (cut at {@value #MAX_EVIDENCE_LENGTH} characters); {@code null} when the score is 0.
 *
 * <p><strong>Trigger markers</strong> in the answer text drive the failure paths in demos and tests
 * (checked in this order):
 * <ul>
 *   <li>{@value #FAIL_TRANSIENT}: throws {@link TransientLlmException}</li>
 *   <li>{@value #FAIL_PERMANENT}: throws {@link PermanentLlmException}</li>
 *   <li>{@value #INVALID_JSON}: returns text that is not JSON</li>
 *   <li>{@value #LOW_CONFIDENCE}: confidence 0.3 instead of 0.85</li>
 *   <li>{@value #BAD_EVIDENCE}: every criterion (even at score 0) gets a quote that is not in the answer.
 *       It combines with {@value #LOW_CONFIDENCE}.</li>
 * </ul>
 */
@Component
@Profile("mock")
public class MockLlmClient implements LlmClient {

    public static final String FAIL_TRANSIENT = "[[mock:fail-transient]]";
    public static final String FAIL_PERMANENT = "[[mock:fail-permanent]]";
    public static final String LOW_CONFIDENCE = "[[mock:low-confidence]]";
    public static final String INVALID_JSON = "[[mock:invalid-json]]";
    public static final String BAD_EVIDENCE = "[[mock:bad-evidence]]";

    static final double DEFAULT_CONFIDENCE = 0.85;
    static final double LOW_CONFIDENCE_VALUE = 0.3;
    static final int MAX_EVIDENCE_LENGTH = 300;
    private static final int MIN_WORD_LENGTH = 3;
    private static final BigDecimal TWO = BigDecimal.valueOf(2);

    /** A short list is enough: the goal is only to keep "the", "and" and similar from counting as overlap. */
    private static final Set<String> STOP_WORDS = Set.of(
            "the", "and", "for", "are", "was", "were", "with", "that", "this", "from", "into", "have", "has",
            "had", "not", "but", "can", "its", "their", "there", "which", "when", "what", "how", "why", "who",
            "does", "did", "than", "then", "them", "they", "you", "your", "our", "all", "any", "also", "such",
            "about", "been", "being", "will", "would", "should", "could", "explain", "describe", "state",
            "give", "mentions", "mention", "states", "describes", "explains", "student", "answer");

    private static final Pattern SENTENCE_BREAK = Pattern.compile("(?<=[.!?])\\s+|\\R+");

    private final ObjectMapper objectMapper;

    public MockLlmClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public LlmResult evaluate(LlmRequest request) {
        EvaluationContext context = request.context();
        String answer = context.answerText();

        // Messages are fixed texts: they must not echo the answer, like the real client's.
        if (answer.contains(FAIL_TRANSIENT)) {
            throw new TransientLlmException("Mock LLM: simulated transient failure");
        }
        if (answer.contains(FAIL_PERMANENT)) {
            throw new PermanentLlmException("Mock LLM: simulated permanent failure");
        }
        if (answer.contains(INVALID_JSON)) {
            return new LlmResult("Mock LLM: this output is deliberately not JSON {");
        }

        boolean badEvidence = answer.contains(BAD_EVIDENCE);
        double confidence = answer.contains(LOW_CONFIDENCE) ? LOW_CONFIDENCE_VALUE : DEFAULT_CONFIDENCE;

        Set<String> answerWords = new HashSet<>(MockText.tokens(answer));
        List<String> sentences = sentences(answer);

        ObjectNode root = objectMapper.createObjectNode();
        ArrayNode criteria = root.putArray("criteria");
        for (Criterion criterion : context.criteria()) {
            criteria.add(gradeCriterion(criterion, answer, answerWords, sentences, badEvidence));
        }
        root.put("confidence", confidence);

        try {
            return new LlmResult(objectMapper.writeValueAsString(root));
        } catch (JsonProcessingException e) {
            // Cannot happen for a tree of plain nodes. The cause is dropped so no content can leak.
            throw new IllegalStateException("Mock LLM could not serialise its output");
        }
    }

    private ObjectNode gradeCriterion(Criterion criterion, String answer, Set<String> answerWords,
                                      List<String> sentences, boolean badEvidence) {
        Set<String> significant = significantWords(criterion.description());
        List<String> matched = new ArrayList<>();
        for (String word : significant) {
            if (answerWords.contains(word)) {
                matched.add(word);
            }
        }

        BigDecimal score = significant.isEmpty()
                ? BigDecimal.ZERO
                : roundToHalf(criterion.maxMarks().multiply(BigDecimal.valueOf(matched.size()))
                        .divide(BigDecimal.valueOf(significant.size()), 10, RoundingMode.HALF_UP));
        // Rounding up can overshoot a max that is not a multiple of 0.5 (numeric(5,1) allows 2.3).
        // Step down so the score stays on the 0.5 grid and within the max.
        if (score.compareTo(criterion.maxMarks()) > 0) {
            score = score.subtract(BigDecimal.valueOf(0.5));
        }

        String evidence;
        if (badEvidence) {
            evidence = fabricatedQuote(answer);
        } else if (score.signum() == 0) {
            evidence = null;
        } else {
            evidence = bestSentence(sentences, matched);
        }

        ObjectNode node = objectMapper.createObjectNode();
        node.put("criterionId", criterion.id().toString());
        node.put("score", score.doubleValue());
        node.put("justification", "Mock grading: " + matched.size() + " of " + significant.size()
                + " key terms of the criterion found in the answer"
                + (matched.isEmpty() ? "." : " (" + String.join(", ", matched) + ")."));
        if (evidence == null) {
            node.putNull("evidence");
        } else {
            node.put("evidence", evidence);
        }
        return node;
    }

    private static Set<String> significantWords(String description) {
        Set<String> words = new LinkedHashSet<>();
        for (String token : MockText.tokens(description)) {
            if (token.length() >= MIN_WORD_LENGTH && !STOP_WORDS.contains(token)) {
                words.add(token);
            }
        }
        return words;
    }

    /** Nearest multiple of 0.5, halves rounded up. */
    private static BigDecimal roundToHalf(BigDecimal value) {
        return value.multiply(TWO).setScale(0, RoundingMode.HALF_UP).divide(TWO);
    }

    /** Pieces are contiguous parts of the answer, so each stripped piece is a verbatim substring of it. */
    private static List<String> sentences(String answer) {
        List<String> sentences = new ArrayList<>();
        for (String piece : SENTENCE_BREAK.split(answer)) {
            String sentence = piece.strip();
            if (!sentence.isEmpty()) {
                sentences.add(sentence);
            }
        }
        return sentences;
    }

    /** The sentence with the most matched words (the first one on a tie), cut to a bounded length. */
    private static String bestSentence(List<String> sentences, List<String> matched) {
        String best = null;
        int bestCount = 0;
        for (String sentence : sentences) {
            Set<String> words = new HashSet<>(MockText.tokens(sentence));
            int count = 0;
            for (String word : matched) {
                if (words.contains(word)) {
                    count++;
                }
            }
            if (count > bestCount) {
                best = sentence;
                bestCount = count;
            }
        }
        if (best == null) {
            return null;
        }
        // A prefix of a verbatim sentence is still a verbatim substring of the answer.
        return best.length() > MAX_EVIDENCE_LENGTH ? best.substring(0, MAX_EVIDENCE_LENGTH).strip() : best;
    }

    /** A quote that is guaranteed not to occur in the answer. */
    private static String fabricatedQuote(String answer) {
        String quote = "Mock fabricated quotation that the student never wrote";
        while (answer.contains(quote)) {
            quote += "~";
        }
        return quote;
    }
}
