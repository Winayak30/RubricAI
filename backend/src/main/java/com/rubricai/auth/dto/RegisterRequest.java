package com.rubricai.auth.dto;

import com.rubricai.auth.user.Role;
import com.rubricai.common.validation.Utf8MaxBytes;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "must not be blank")
        @Email(message = "must be a valid email address")
        @Size(max = 254, message = "must be at most 254 characters")
        String email,

        @NotBlank(message = "must not be blank")
        @Size(min = 8, message = "must be at least 8 characters")
        @Utf8MaxBytes(72)
        String password,

        @NotNull(message = "must be TEACHER or STUDENT")
        Role role) {
}
