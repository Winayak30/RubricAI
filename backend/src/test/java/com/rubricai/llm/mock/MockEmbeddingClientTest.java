package com.rubricai.llm.mock;

import static org.assertj.core.api.Assertions.assertThat;

import com.rubricai.llm.EmbeddingClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Plain unit tests: no Spring, no containers, no network. */
class MockEmbeddingClientTest {

    private static final int DIMENSION = 1536; // vector(1536) in the V1 migration

    private final MockEmbeddingClient client = new MockEmbeddingClient(DIMENSION);

    private static final String PHOTOSYNTHESIS =
            "Photosynthesis converts light energy into chemical energy stored in glucose inside plants";
    private static final String PHOTOSYNTHESIS_PARAPHRASE =
            "Plants store chemical energy in glucose, made by photosynthesis from light energy";

    @Test
    void producesExactlyTheConfiguredDimension() {
        assertThat(client.dimension()).isEqualTo(DIMENSION);
        assertThat(client.embed(PHOTOSYNTHESIS)).hasSize(DIMENSION);
        assertThat(new MockEmbeddingClient(64).embed(PHOTOSYNTHESIS)).hasSize(64);
        assertThat(new MockEmbeddingClient(64).dimension()).isEqualTo(64);
    }

    @Test
    void isDeterministicAcrossCallsAndInstances() {
        assertThat(client.embed(PHOTOSYNTHESIS)).containsExactly(client.embed(PHOTOSYNTHESIS));
        assertThat(new MockEmbeddingClient(DIMENSION).embed(PHOTOSYNTHESIS))
                .containsExactly(client.embed(PHOTOSYNTHESIS));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            PHOTOSYNTHESIS,
            "a",
            "",
            "   ",
            "!!! ??? ...",
            "Ünïcödé テキスト текст 123",
            "word word word word word"
    })
    void everyVectorHasUnitLength(String text) {
        assertThat(norm(client.embed(text))).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-5));
    }

    @Test
    void identicalTextsScoreOne() {
        assertThat(cosine(client.embed(PHOTOSYNTHESIS), client.embed(PHOTOSYNTHESIS)))
                .isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-6));
    }

    @Test
    void caseAndPunctuationDoNotChangeTheVector() {
        assertThat(cosine(client.embed("Light, ENERGY and Plants!"), client.embed("light energy and plants")))
                .isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-6));
    }

    @Test
    void similarTextScoresHigherThanUnrelatedText() {
        float[] base = client.embed(PHOTOSYNTHESIS);
        double similar = cosine(base, client.embed(PHOTOSYNTHESIS_PARAPHRASE));
        double unrelated1 = cosine(base, client.embed("The French Revolution began in 1789 with the storming of the Bastille"));
        double unrelated2 = cosine(base, client.embed("Binary search halves a sorted array until the target is found"));

        assertThat(similar).isGreaterThan(unrelated1 + 0.3);
        assertThat(similar).isGreaterThan(unrelated2 + 0.3);
        assertThat(similar).isGreaterThan(0.5);
        assertThat(unrelated1).isLessThan(0.3);
        assertThat(unrelated2).isLessThan(0.3);
    }

    @Test
    void moreSharedWordsMeansHigherSimilarity() {
        float[] base = client.embed("red green blue yellow orange purple");
        double three = cosine(base, client.embed("red green blue cat dog bird"));
        double five = cosine(base, client.embed("red green blue yellow orange fish"));
        assertThat(five).isGreaterThan(three);
    }

    @Test
    void textWithoutWordsStillGetsAStableUnitVector() {
        assertThat(client.embed("")).containsExactly(client.embed("  ...  "));
    }

    @Test
    void implementsTheInterface() {
        EmbeddingClient asInterface = client;
        assertThat(asInterface.embed("x")).hasSize(asInterface.dimension());
    }

    static double norm(float[] v) {
        double sum = 0;
        for (float x : v) {
            sum += (double) x * x;
        }
        return Math.sqrt(sum);
    }

    static double cosine(float[] a, float[] b) {
        double dot = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
        }
        return dot / (norm(a) * norm(b));
    }
}
