package com.rubricai.exam.question;

import com.rubricai.common.error.InvalidRequestException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Normalises the keyword list of a question: trim, drop blanks, drop case-insensitive duplicates (the
 * first spelling wins), then enforce the limits. Limits are checked <em>after</em> normalising, so a
 * list of 40 entries that collapses to 20 distinct keywords is valid.
 */
public final class Keywords {

    public static final int MAX_COUNT = 30;
    public static final int MAX_LENGTH = 100;

    private Keywords() {
    }

    public static List<String> normalize(List<String> raw) {
        if (raw == null) {
            return List.of();
        }
        Set<String> seen = new HashSet<>();
        List<String> result = new ArrayList<>();
        for (String keyword : raw) {
            if (keyword == null) {
                continue;
            }
            String trimmed = keyword.strip();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.length() > MAX_LENGTH) {
                throw new InvalidRequestException("keywords",
                        "each keyword must be at most " + MAX_LENGTH + " characters");
            }
            // Locale.ROOT so the Turkish dotless i cannot change which keywords count as duplicates.
            if (seen.add(trimmed.toLowerCase(Locale.ROOT))) {
                result.add(trimmed);
            }
        }
        if (result.size() > MAX_COUNT) {
            throw new InvalidRequestException("keywords", "at most " + MAX_COUNT + " distinct keywords are allowed");
        }
        return List.copyOf(result);
    }
}
