package com.rubricai.evaluation.scoring;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class KeywordMatcherTest {

    @Test
    void matchesWholeWordsAndPhrasesIgnoringCaseAndDuplicates() {
        String answer = "The art of covalent   bonding creates a molecule. Art is repeated!";
        List<String> keywords = List.of("ART", "art", "covalent bond", "covalent bonding", "ionic");

        BigDecimal cov = KeywordMatcher.coverage(answer, keywords).orElseThrow();
        // Distinct keywords: "art", "covalent bond" (no), "covalent bonding" (yes), "ionic" (no) => 2 of 4 = 0.5
        assertThat(cov).isEqualByComparingTo("0.5");
    }

    @Test
    void doesNotMatchSubstringsInsideOtherWords() {
        assertThat(KeywordMatcher.coverage("The party started early.", List.of("art")).orElseThrow())
                .isEqualByComparingTo("0");
    }

    @Test
    void returnsEmptyWhenNoKeywordsDefined() {
        assertThat(KeywordMatcher.coverage("Any answer", List.of())).isEmpty();
        assertThat(KeywordMatcher.coverage("Any answer", null)).isEmpty();
    }
}
