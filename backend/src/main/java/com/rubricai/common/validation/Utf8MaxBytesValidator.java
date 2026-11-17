package com.rubricai.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.nio.charset.StandardCharsets;

public class Utf8MaxBytesValidator implements ConstraintValidator<Utf8MaxBytes, String> {

    private int maxBytes;

    @Override
    public void initialize(Utf8MaxBytes annotation) {
        this.maxBytes = annotation.value();
    }

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        // null is left to @NotNull / @NotBlank, as bean validation convention requires.
        return value == null || value.getBytes(StandardCharsets.UTF_8).length <= maxBytes;
    }
}
