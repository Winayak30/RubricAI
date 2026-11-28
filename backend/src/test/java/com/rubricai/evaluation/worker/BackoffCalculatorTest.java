package com.rubricai.evaluation.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class BackoffCalculatorTest {

    @Test
    void computesExponentialBackoffWithCap() {
        assertThat(BackoffCalculator.delayMs(1, 2000, 60000)).isEqualTo(2000);
        assertThat(BackoffCalculator.delayMs(2, 2000, 60000)).isEqualTo(4000);
        assertThat(BackoffCalculator.delayMs(3, 2000, 60000)).isEqualTo(8000);
        assertThat(BackoffCalculator.delayMs(6, 2000, 60000)).isEqualTo(60000);
        assertThat(BackoffCalculator.delayMs(100, 2000, 60000)).isEqualTo(60000);
    }

    @Test
    void nonPositiveDeliveryCountTreatedAsFirstAttempt() {
        assertThat(BackoffCalculator.delayMs(0, 500, 5000)).isEqualTo(500);
        assertThat(BackoffCalculator.delayMs(-3, 500, 5000)).isEqualTo(500);
    }

    @Test
    void rejectsNonPositiveBaseOrCap() {
        assertThatThrownBy(() -> BackoffCalculator.delayMs(1, 0, 5000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BackoffCalculator.delayMs(1, 500, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
