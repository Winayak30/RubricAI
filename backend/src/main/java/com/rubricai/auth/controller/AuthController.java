package com.rubricai.auth.controller;

import com.rubricai.auth.dto.CurrentUserResponse;
import com.rubricai.auth.dto.LoginRequest;
import com.rubricai.auth.dto.LoginResponse;
import com.rubricai.auth.dto.RegisterRequest;
import com.rubricai.auth.dto.RegisterResponse;
import com.rubricai.auth.security.AuthenticatedUser;
import com.rubricai.auth.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public RegisterResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        // getRemoteAddr() is the TCP peer, which a client cannot forge. We deliberately do NOT read
        // X-Forwarded-For: any client can set that header to a new value on every request and walk
        // around the rate limit. Behind a trusted reverse proxy this will need the proxy configured
        // to forward the real address (a later sub-task, when the proxy exists).
        return authService.login(request, http.getRemoteAddr());
    }

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public CurrentUserResponse me(@AuthenticationPrincipal AuthenticatedUser caller) {
        return authService.currentUser(caller);
    }
}
