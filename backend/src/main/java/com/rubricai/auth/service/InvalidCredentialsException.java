package com.rubricai.auth.service;

import com.rubricai.common.error.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Login failed. The message is identical whether the email is unknown or the password is wrong, so
 * a caller cannot use the response to find out which emails have accounts.
 */
public class InvalidCredentialsException extends ApiException {

    public InvalidCredentialsException() {
        super(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password");
    }
}
