package com.rubricai.auth.dto;

import com.rubricai.common.validation.Utf8MaxBytes;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * No minimum password length here on purpose: login must not hint at the password policy, and a
 * wrong password of any length just gets the generic 401.
 */
public record LoginRequest(
        @NotBlank(message = "must not be blank")
        @Email(message = "must be a valid email address")
        @Size(max = 254, message = "must be at most 254 characters")
        String email,

        @NotBlank(message = "must not be blank")
        @Utf8MaxBytes(72)
        String password) {
}
