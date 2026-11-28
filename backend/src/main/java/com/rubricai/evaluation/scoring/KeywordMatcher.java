package com.rubricai.evaluation.scoring;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Computes keyword coverage ({@code matched / total}) using NFKC-normalised, case-insensitive,
 * whole-word/whole-phrase matching. Returns {@link Optional#empty()} when no keywords are defined.
 */
public final class KeywordMatcher {

    private static final Pattern FORMAT_CHARS = Pattern.compile("\\p{Cf}+");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private KeywordMatcher() {
    }

    public static Optional<BigDecimal> coverage(String answer, List<String> keywords) {
        if (keywords == null || keywords.isEmpty()) {
            return Optional.empty();
        }
        Set<String> distinct = new LinkedHashSet<>();
        for (String kw : keywords) {
            String normalized = normalizeText(kw);
            if (!normalized.isEmpty()) {
                distinct.add(normalized);
            }
        }
        if (distinct.isEmpty()) {
            return Optional.empty();
        }

        String normalizedAnswer = normalizeText(answer);
        int matched = 0;
        for (String kw : distinct) {
            if (matchesWholePhrase(normalizedAnswer, kw)) {
                matched++;
            }
        }
        BigDecimal ratio = BigDecimal.valueOf(matched)
                .divide(BigDecimal.valueOf(distinct.size()), 10, RoundingMode.HALF_UP);
        return Optional.of(ratio);
    }

    private static boolean matchesWholePhrase(String normalizedAnswer, String normalizedKeyword) {
        if (normalizedAnswer.isEmpty()) {
            return false;
        }
        String[] parts = WHITESPACE.split(normalizedKeyword);
        StringBuilder regex = new StringBuilder("(?<![\\p{L}\\p{N}_])");
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                regex.append("\\s+");
            }
            regex.append(Pattern.quote(parts[i]));
        }
        regex.append("(?![\\p{L}\\p{N}_])");
        return Pattern.compile(regex.toString()).matcher(normalizedAnswer).find();
    }

    private static String normalizeText(String input) {
        if (input == null) {
            return "";
        }
        String nfkc = Normalizer.normalize(input, Normalizer.Form.NFKC);
        String stripped = FORMAT_CHARS.matcher(nfkc).replaceAll("");
        return WHITESPACE.matcher(stripped).replaceAll(" ").strip().toLowerCase(Locale.ROOT);
    }
}
