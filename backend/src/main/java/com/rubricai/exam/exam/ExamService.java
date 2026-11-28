package com.rubricai.exam.exam;

import com.rubricai.auth.security.AuthenticatedUser;
import com.rubricai.auth.security.Ownership;
import com.rubricai.auth.user.Role;
import com.rubricai.common.error.ConflictException;
import com.rubricai.common.web.PageRequests;
import com.rubricai.common.web.PageResponse;
import com.rubricai.exam.ExamAccess;
import com.rubricai.exam.QuestionSubmissionGuard;
import com.rubricai.exam.exam.dto.ExamPublicResponse;
import com.rubricai.exam.exam.dto.ExamRequest;
import com.rubricai.exam.exam.dto.ExamResponse;
import com.rubricai.exam.exam.dto.ExamView;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ExamService {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));

    private final ExamRepository exams;
    private final ExamAccess access;
    private final QuestionSubmissionGuard guard;
    private final Clock clock;

    public ExamService(ExamRepository exams, ExamAccess access, QuestionSubmissionGuard guard, Clock clock) {
        this.exams = exams;
        this.access = access;
        this.guard = guard;
        this.clock = clock;
    }

    /** A teacher sees only their own exams; a student sees all of them (students pick an exam to answer). */
    @Transactional(readOnly = true)
    public PageResponse<ExamView> list(AuthenticatedUser caller, Pageable requested) {
        Pageable pageable = PageRequests.of(requested, NEWEST_FIRST);
        if (caller.role() == Role.TEACHER) {
            Page<Exam> page = exams.findByTeacherId(caller.id(), pageable);
            List<UUID> examIds = page.map(Exam::getId).getContent();
            Map<UUID, Long> counts = guard.countSubmissionsByExam(examIds);
            return PageResponse.from(page, e -> ExamResponse.from(e, counts.getOrDefault(e.getId(), 0L)));
        }
        Page<Exam> all = exams.findAll(pageable);
        return PageResponse.from(all, ExamPublicResponse::from);
    }

    @Transactional(readOnly = true)
    public ExamView get(UUID id, AuthenticatedUser caller) {
        if (caller.role() == Role.TEACHER) {
            Exam exam = access.requireOwnedExam(id, caller);
            long count = guard.countSubmissionsByExam(List.of(id)).getOrDefault(id, 0L);
            return ExamResponse.from(exam, count);
        }
        return ExamPublicResponse.from(exams.findById(id).orElseThrow(() -> Ownership.notFound("Exam")));
    }

    @Transactional
    public ExamResponse create(ExamRequest request, AuthenticatedUser caller) {
        return ExamResponse.from(exams.save(new Exam(caller.id(), request.title(), clock.instant())));
    }

    @Transactional
    public ExamResponse update(UUID id, ExamRequest request, AuthenticatedUser caller) {
        Exam exam = access.requireOwnedExam(id, caller);
        exam.rename(request.title(), clock.instant());
        return ExamResponse.from(exams.save(exam));
    }

    /**
     * Deleting an exam removes its questions and their criteria: the foreign keys in V1 are
     * {@code ON DELETE CASCADE}, so the database does it in the same statement. Refused (409) while any
     * submission exists, because answers and evaluations must not lose the rubric they were graded against.
     */
    @Transactional
    public void delete(UUID id, AuthenticatedUser caller) {
        Exam exam = access.requireOwnedExam(id, caller);
        if (guard.hasSubmissionsForExam(id)) {
            throw new ConflictException("The exam has submissions and cannot be deleted");
        }
        exams.delete(exam);
    }
}
