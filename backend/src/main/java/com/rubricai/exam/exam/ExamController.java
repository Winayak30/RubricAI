package com.rubricai.exam.exam;

import com.rubricai.auth.security.AuthenticatedUser;
import com.rubricai.common.web.PageResponse;
import com.rubricai.exam.exam.dto.ExamRequest;
import com.rubricai.exam.exam.dto.ExamResponse;
import com.rubricai.exam.exam.dto.ExamView;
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

@RestController
@RequestMapping("/api/exams")
public class ExamController {

    private final ExamService service;

    public ExamController(ExamService service) {
        this.service = service;
    }

    /** Teacher: own exams. Student: all exams. Page size is capped at 100. */
    @GetMapping
    @PreAuthorize("hasAnyRole('TEACHER','STUDENT')")
    public PageResponse<ExamView> list(@AuthenticationPrincipal AuthenticatedUser user, Pageable pageable) {
        return service.list(user, pageable);
    }

    @PostMapping
    @PreAuthorize("hasRole('TEACHER')")
    public ResponseEntity<ExamResponse> create(@AuthenticationPrincipal AuthenticatedUser user,
                                               @Valid @RequestBody ExamRequest request) {
        ExamResponse created = service.create(request, user);
        return ResponseEntity.created(URI.create("/api/exams/" + created.id())).body(created);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('TEACHER','STUDENT')")
    public ExamView get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return service.get(id, user);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    public ExamResponse update(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id,
                               @Valid @RequestBody ExamRequest request) {
        return service.update(id, request, user);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        service.delete(id, user);
    }
}
