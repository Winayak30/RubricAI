package com.rubricai.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.math.BigDecimal;

public class HalfStepValidator implements ConstraintValidator<HalfStep, BigDecimal> {

    private static final BigDecimal TWO = BigDecimal.valueOf(2);

    @Override
    public boolean isValid(BigDecimal value, ConstraintValidatorContext context) {
        // Exact decimal arithmetic: 2.25 * 2 = 4.50 leaves a remainder of 0.50, while 2.5 * 2 = 5.0 does not.
        // (A double would call 0.1 + 0.4 "not 0.5".)
        return value == null || value.multiply(TWO).remainder(BigDecimal.ONE).signum() == 0;
    }
}
