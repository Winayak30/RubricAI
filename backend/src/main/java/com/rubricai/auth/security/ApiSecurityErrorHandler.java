package com.rubricai.auth.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rubricai.common.error.ApiError;
import com.rubricai.common.error.ApiErrorFactory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

/**
 * Writes 401 and 403 responses produced inside the security filter chain, which runs before Spring MVC
 * and therefore before {@code GlobalExceptionHandler}. Without this, Spring Security would send its own
 * empty or HTML error response instead of our {@link ApiError} JSON with the trace id.
 */
@Component
public class ApiSecurityErrorHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final ApiErrorFactory errors;
    private final ObjectMapper objectMapper;

    public ApiSecurityErrorHandler(ApiErrorFactory errors, ObjectMapper objectMapper) {
        this.errors = errors;
        this.objectMapper = objectMapper;
    }

    /** No token, or an invalid, tampered or expired one, on a protected path. */
    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        response.setHeader("WWW-Authenticate", "Bearer");
        write(response, HttpStatus.UNAUTHORIZED, errors.unauthorized(request.getRequestURI()));
    }

    /** Authenticated, but not allowed (for example a URL-level rule). Method-level denials are handled in the MVC advice. */
    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        write(response, HttpStatus.FORBIDDEN, errors.forbidden(request.getRequestURI()));
    }

    private void write(HttpServletResponse response, HttpStatus status, ApiError body) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), body);
    }
}
