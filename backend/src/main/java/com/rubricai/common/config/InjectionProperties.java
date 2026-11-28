package com.rubricai.common.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Configurable prompt-injection regex heuristics. Compiled eagerly at startup so a broken pattern
 * fails boot instead of failing on the first student submission.
 */
@Validated
@ConfigurationProperties(prefix = "rubricai.injection")
public record InjectionProperties(
        @NotEmpty(message = "rubricai.injection.patterns must not be empty")
        List<@NotBlank String> patterns) {

    public InjectionProperties {
        patterns = patterns == null ? List.of() : List.copyOf(patterns);
        for (String regex : patterns) {
            if (regex != null && !regex.isBlank()) {
                Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);
            }
        }
    }

    public List<Pattern> compiledPatterns() {
        return patterns.stream()
                .map(regex -> Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.MULTILINE))
                .toList();
    }
}
