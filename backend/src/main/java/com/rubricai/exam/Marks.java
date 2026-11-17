package com.rubricai.exam;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Marks are stored as numeric(5,1). Request values are already multiples of 0.5, so scaling to one decimal is exact. */
public final class Marks {

    private Marks() {
    }

    /** {@code 10} and {@code 10.00} both become {@code 10.0}, so responses look the same before and after a reload. */
    public static BigDecimal normalize(BigDecimal marks) {
        return marks.setScale(1, RoundingMode.UNNECESSARY);
    }
}
