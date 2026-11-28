package com.rubricai.evaluation.pipeline;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rubricai.exam.Marks;
import com.rubricai.exam.rubric.RubricCriterion;
import com.rubricai.llm.LlmResult;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Validates raw LLM JSON output against schema, rubric criterion coverage, score ranges (0.5 step,
 * no silent clamping), and soft verbatim-evidence matching.
 */
@Component
public class LlmResponseValidator {

    private static final BigDecimal TWO = BigDecimal.valueOf(2);
    private static final Pattern FORMAT_CHARS = Pattern.compile("\\p{Cf}+");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private final ObjectMapper objectMapper;

    public LlmResponseValidator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public record ValidatedCriterion(
            UUID criterionId,
            BigDecimal score,
            String justification,
            String evidence) {
    }

    public record ValidatedResponse(
            List<ValidatedCriterion> criteria,
            BigDecimal confidence,
            int unverifiedCriteriaCount) {
    }

    public record ValidationResult(
            List<String> hardErrors,
            List<String> evidenceErrors,
            ValidatedResponse response) {

        public boolean isFullyValid() {
            return hardErrors.isEmpty() && evidenceErrors.isEmpty();
        }

        public boolean hasHardErrors() {
            return !hardErrors.isEmpty();
        }

        public List<String> allErrors() {
            List<String> all = new ArrayList<>(hardErrors.size() + evidenceErrors.size());
            all.addAll(hardErrors);
            all.addAll(evidenceErrors);
            return List.copyOf(all);
        }
    }

    public ValidationResult validate(LlmResult result, String answerText, List<RubricCriterion> expectedCriteria) {
        List<String> hardErrors = new ArrayList<>();
        List<String> evidenceErrors = new ArrayList<>();

        if (result == null || result.rawOutput() == null || result.rawOutput().isBlank()) {
            hardErrors.add("LLM response is empty");
            return new ValidationResult(List.copyOf(hardErrors), List.of(), null);
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(result.rawOutput());
        } catch (JsonProcessingException e) {
            hardErrors.add("Output is not valid JSON");
            return new ValidationResult(List.copyOf(hardErrors), List.of(), null);
        }

        if (root == null || !root.isObject()) {
            hardErrors.add("Root JSON value must be an object");
            return new ValidationResult(List.copyOf(hardErrors), List.of(), null);
        }

        // Validate confidence in [0, 1]
        BigDecimal confidence = null;
        JsonNode confNode = root.get("confidence");
        if (confNode == null || !confNode.isNumber()) {
            hardErrors.add("'confidence' must be a number in [0, 1]");
        } else {
            confidence = confNode.decimalValue();
            if (confidence.signum() < 0 || confidence.compareTo(BigDecimal.ONE) > 0) {
                hardErrors.add("'confidence' must be between 0 and 1");
            }
        }

        JsonNode criteriaNode = root.get("criteria");
        if (criteriaNode == null || !criteriaNode.isArray()) {
            hardErrors.add("'criteria' must be an array");
            return new ValidationResult(List.copyOf(hardErrors), List.of(), null);
        }

        Map<UUID, RubricCriterion> expectedById = new HashMap<>();
        for (RubricCriterion c : expectedCriteria) {
            expectedById.put(c.getId(), c);
        }

        String normalizedAnswer = normalizeForEvidence(answerText);
        Set<UUID> seen = new HashSet<>();
        Map<UUID, ValidatedCriterion> validatedById = new HashMap<>();
        int unverifiedCount = 0;

        for (int i = 0; i < criteriaNode.size(); i++) {
            JsonNode item = criteriaNode.get(i);
            if (!item.isObject()) {
                hardErrors.add("criteria[" + i + "] must be an object");
                continue;
            }

            UUID criterionId = parseUuid(item.get("criterionId"));
            if (criterionId == null) {
                hardErrors.add("criteria[" + i + "].criterionId must be a valid UUID");
                continue;
            }
            RubricCriterion expected = expectedById.get(criterionId);
            if (expected == null) {
                hardErrors.add("Unknown criterionId: " + criterionId);
                continue;
            }
            if (!seen.add(criterionId)) {
                hardErrors.add("Duplicate criterionId: " + criterionId);
                continue;
            }

            JsonNode scoreNode = item.get("score");
            BigDecimal score = null;
            if (scoreNode == null || !scoreNode.isNumber()) {
                hardErrors.add("score for criterion " + criterionId + " must be a number");
            } else {
                BigDecimal rawScore = scoreNode.decimalValue();
                if (rawScore.signum() < 0 || rawScore.compareTo(expected.getMaxMarks()) > 0) {
                    hardErrors.add("score for criterion " + criterionId + " must be between 0 and "
                            + expected.getMaxMarks().toPlainString());
                } else if (rawScore.multiply(TWO).remainder(BigDecimal.ONE).signum() != 0) {
                    hardErrors.add("score for criterion " + criterionId + " must be a multiple of 0.5");
                } else {
                    score = Marks.normalize(rawScore);
                }
            }

            JsonNode justNode = item.get("justification");
            String justification = (justNode != null && justNode.isTextual()) ? justNode.asText().strip() : null;
            if (justification == null || justification.isBlank()) {
                hardErrors.add("justification for criterion " + criterionId + " must not be blank");
            }

            // Soft evidence check
            JsonNode evNode = item.get("evidence");
            String rawEvidence = null;
            if (evNode != null && !evNode.isNull()) {
                if (!evNode.isTextual()) {
                    evidenceErrors.add("evidence for criterion " + criterionId + " must be a string or null");
                } else {
                    String trimmed = evNode.asText().strip();
                    if (!trimmed.isEmpty()) {
                        rawEvidence = trimmed;
                    }
                }
            }

            String finalEvidence = rawEvidence;
            if (score != null) {
                if (rawEvidence == null) {
                    if (score.signum() > 0) {
                        evidenceErrors.add("evidence for criterion " + criterionId + " must quote the answer when score > 0");
                        unverifiedCount++;
                    }
                } else {
                    String normalizedEvidence = normalizeForEvidence(rawEvidence);
                    if (normalizedEvidence.isEmpty() || !normalizedAnswer.contains(normalizedEvidence)) {
                        evidenceErrors.add("evidence for criterion " + criterionId + " is not a verbatim quote of the answer");
                        finalEvidence = null;
                        unverifiedCount++;
                    }
                }
            }

            if (score != null && justification != null) {
                validatedById.put(criterionId, new ValidatedCriterion(criterionId, score, justification, finalEvidence));
            }
        }

        for (RubricCriterion expected : expectedCriteria) {
            if (!seen.contains(expected.getId())) {
                hardErrors.add("Missing criterionId: " + expected.getId());
            }
        }

        if (!hardErrors.isEmpty()) {
            return new ValidationResult(List.copyOf(hardErrors), List.copyOf(evidenceErrors), null);
        }

        List<ValidatedCriterion> ordered = expectedCriteria.stream()
                .map(c -> validatedById.get(c.getId()))
                .toList();
        return new ValidationResult(
                List.of(),
                List.copyOf(evidenceErrors),
                new ValidatedResponse(ordered, confidence, unverifiedCount));
    }

    private static UUID parseUuid(JsonNode node) {
        if (node == null || !node.isTextual() || node.asText().isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(node.asText().strip());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static String normalizeForEvidence(String text) {
        if (text == null) {
            return "";
        }
        String nfkc = Normalizer.normalize(text, Normalizer.Form.NFKC);
        String stripped = FORMAT_CHARS.matcher(nfkc).replaceAll("");
        return WHITESPACE.matcher(stripped).replaceAll(" ").strip();
    }
}
