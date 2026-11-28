package com.rubricai.evaluation.pipeline;

import com.rubricai.common.config.InjectionProperties;
import java.text.Normalizer;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Heuristic prompt-injection detector over student answers.
 *
 * <p>Normalises text with Unicode NFKC and strips invisible format characters ({@code \p{Cf}})
 * before applying case-insensitive patterns configured via {@link InjectionProperties}. Flagged
 * submissions are still evaluated, but are forced to {@code NEEDS_REVIEW}.
 */
@Component
public class InjectionDetector {

    private static final Pattern FORMAT_CHARS = Pattern.compile("\\p{Cf}+");

    private final List<Pattern> patterns;

    public InjectionDetector(InjectionProperties properties) {
        this.patterns = properties.compiledPatterns();
    }

    public boolean isSuspected(String answerText) {
        if (answerText == null || answerText.isBlank()) {
            return false;
        }
        String normalized = normalize(answerText);
        for (Pattern pattern : patterns) {
            if (pattern.matcher(normalized).find()) {
                return true;
            }
        }
        return false;
    }

    static String normalize(String input) {
        String nfkc = Normalizer.normalize(input, Normalizer.Form.NFKC);
        return FORMAT_CHARS.matcher(nfkc).replaceAll("");
    }
}
