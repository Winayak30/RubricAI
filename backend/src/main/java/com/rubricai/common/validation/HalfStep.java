package com.rubricai.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The number must be a multiple of 0.5 (marks are awarded in half-mark steps). {@code null} is left to @NotNull. */
@Documented
@Constraint(validatedBy = HalfStepValidator.class)
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface HalfStep {

    String message() default "must be a multiple of 0.5";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
