package com.rubricai.exam.question;

import com.rubricai.auth.security.AuthenticatedUser;
import com.rubricai.common.web.PageResponse;
import com.rubricai.exam.question.dto.QuestionRequest;
import com.rubricai.exam.question.dto.QuestionResponse;
import com.rubricai.exam.question.dto.QuestionView;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class QuestionController {

    private final QuestionService service;

    public QuestionController(QuestionService service) {
        this.service = service;
    }

    /** Owning teacher: full DTO. Student: public DTO (id, text, maxMarks). Sorted by position. */
    @GetMapping("/api/exams/{examId}/questions")
    @PreAuthorize("hasAnyRole('TEACHER','STUDENT')")
    public PageResponse<QuestionView> list(@AuthenticationPrincipal AuthenticatedUser user,
                                           @PathVariable UUID examId, Pageable pageable) {
        return service.listForExam(examId, user, pageable);
    }

    @PostMapping("/api/exams/{examId}/questions")
    @PreAuthorize("hasRole('TEACHER')")
    public ResponseEntity<QuestionResponse> create(@AuthenticationPrincipal AuthenticatedUser user,
                                                   @PathVariable UUID examId,
                                                   @Valid @RequestBody QuestionRequest request) {
        QuestionResponse created = service.create(examId, request, user);
        return ResponseEntity.created(URI.create("/api/questions/" + created.id())).body(created);
    }

    @GetMapping("/api/questions/{id}")
    @PreAuthorize("hasAnyRole('TEACHER','STUDENT')")
    public QuestionView get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return service.get(id, user);
    }

    @PutMapping("/api/questions/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    public QuestionResponse update(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id,
                                   @Valid @RequestBody QuestionRequest request) {
        return service.update(id, request, user);
    }

    @DeleteMapping("/api/questions/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        service.delete(id, user);
    }
}
