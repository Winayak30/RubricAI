package com.rubricai.submission;

import com.rubricai.auth.security.AuthenticatedUser;
import com.rubricai.common.web.PageResponse;
import com.rubricai.submission.dto.SubmissionCreateResponse;
import com.rubricai.submission.dto.SubmissionRequest;
import com.rubricai.submission.dto.SubmissionResponse;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SubmissionController {

    private final SubmissionService service;

    public SubmissionController(SubmissionService service) {
        this.service = service;
    }

    @PostMapping("/api/submissions")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<SubmissionCreateResponse> submit(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody SubmissionRequest request) {
        SubmissionCreateResponse created = service.submit(request, idempotencyKey, user);
        return ResponseEntity.accepted()
                .location(URI.create("/api/submissions/" + created.id()))
                .body(created);
    }

    @GetMapping("/api/submissions")
    @PreAuthorize("hasRole('STUDENT')")
    public PageResponse<SubmissionResponse> list(
            @AuthenticationPrincipal AuthenticatedUser user,
            Pageable pageable) {
        return service.list(user, pageable);
    }

    @GetMapping("/api/submissions/{id}")
    @PreAuthorize("hasRole('STUDENT')")
    public SubmissionResponse get(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID id) {
        return service.get(id, user);
    }
}
