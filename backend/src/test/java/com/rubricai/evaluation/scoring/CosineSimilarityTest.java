package com.rubricai.evaluation.scoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class CosineSimilarityTest {

    @Test
    void computesIdenticalOrthogonalOppositeAndZeroVectors() {
        assertThat(CosineSimilarity.cosine(new float[]{1f, 2f, 3f}, new float[]{1f, 2f, 3f})).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-6));
        assertThat(CosineSimilarity.cosine(new float[]{1f, 0f}, new float[]{0f, 1f})).isZero();
        assertThat(CosineSimilarity.cosine(new float[]{1f, 0f}, new float[]{-1f, 0f})).isZero();
        assertThat(CosineSimilarity.cosine(new float[]{0f, 0f}, new float[]{1f, 1f})).isZero();
    }

    @Test
    void rejectsNullOrDimensionMismatch() {
        assertThatThrownBy(() -> CosineSimilarity.cosine(null, new float[]{1f}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CosineSimilarity.cosine(new float[]{1f, 2f}, new float[]{1f}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CosineSimilarity.cosine(new float[]{}, new float[]{}))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
