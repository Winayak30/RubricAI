package com.rubricai.evaluation.review;

import com.rubricai.auth.security.AuthenticatedUser;
import com.rubricai.common.web.PageResponse;
import com.rubricai.evaluation.review.dto.EvaluationDetailResponse;
import com.rubricai.evaluation.review.dto.OverrideRequest;
import com.rubricai.evaluation.review.dto.ReviewQueueItem;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReviewController {

    private final ReviewService service;

    public ReviewController(ReviewService service) {
        this.service = service;
    }

    @GetMapping("/api/reviews")
    @PreAuthorize("hasRole('TEACHER')")
    public PageResponse<ReviewQueueItem> queue(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @RequestParam(required = false) UUID examId,
            Pageable pageable) {
        return service.queue(examId, caller, pageable);
    }

    @GetMapping("/api/evaluations/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    public EvaluationDetailResponse detail(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID id) {
        return service.detail(id, caller);
    }

    @PutMapping("/api/evaluations/{id}/override")
    @PreAuthorize("hasRole('TEACHER')")
    public EvaluationDetailResponse override(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID id,
            @Valid @RequestBody OverrideRequest request) {
        return service.override(id, request, caller);
    }
}
