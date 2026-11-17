package com.rubricai.exam.rubric;

import com.rubricai.auth.security.AuthenticatedUser;
import com.rubricai.common.web.PageResponse;
import com.rubricai.exam.rubric.dto.CriterionRequest;
import com.rubricai.exam.rubric.dto.CriterionResponse;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Teacher-only: the rubric is part of the answer key. */
@RestController
@RequestMapping("/api/questions/{questionId}/criteria")
@PreAuthorize("hasRole('TEACHER')")
public class RubricController {

    private final RubricService service;

    public RubricController(RubricService service) {
        this.service = service;
    }

    @GetMapping
    public PageResponse<CriterionResponse> list(@AuthenticationPrincipal AuthenticatedUser user,
                                                @PathVariable UUID questionId, Pageable pageable) {
        return service.list(questionId, user, pageable);
    }

    @PostMapping
    public ResponseEntity<CriterionResponse> create(@AuthenticationPrincipal AuthenticatedUser user,
                                                    @PathVariable UUID questionId,
                                                    @Valid @RequestBody CriterionRequest request) {
        CriterionResponse created = service.create(questionId, request, user);
        return ResponseEntity.created(URI.create("/api/questions/" + questionId + "/criteria/" + created.id()))
                .body(created);
    }

    @PutMapping("/{criterionId}")
    public CriterionResponse update(@AuthenticationPrincipal AuthenticatedUser user,
                                    @PathVariable UUID questionId, @PathVariable UUID criterionId,
                                    @Valid @RequestBody CriterionRequest request) {
        return service.update(questionId, criterionId, request, user);
    }

    @DeleteMapping("/{criterionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AuthenticatedUser user,
                       @PathVariable UUID questionId, @PathVariable UUID criterionId) {
        service.delete(questionId, criterionId, user);
    }
}
