package com.rubricai.demo;

import static org.assertj.core.api.Assertions.assertThat;

import com.rubricai.auth.AbstractAuthTest;
import com.rubricai.auth.user.UserRepository;
import com.rubricai.evaluation.EvaluationRepository;
import com.rubricai.evaluation.EvaluationStatus;
import com.rubricai.exam.exam.Exam;
import com.rubricai.exam.exam.ExamRepository;
import com.rubricai.exam.question.Question;
import com.rubricai.exam.question.QuestionRepository;
import com.rubricai.submission.Submission;
import com.rubricai.submission.SubmissionRepository;
import com.rubricai.submission.SubmissionStatus;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@ActiveProfiles({"test", "mock"})
@TestPropertySource(properties = {
        "rubricai.demo.seed=true"
})
class DemoDataLoaderTest extends AbstractAuthTest {

    @Autowired
    private DemoDataLoader demoDataLoader;

    @Autowired
    private UserRepository users;

    @Autowired
    private ExamRepository exams;

    @Autowired
    private QuestionRepository questions;

    @Autowired
    private SubmissionRepository submissions;

    @Autowired
    private EvaluationRepository evaluations;

    @Test
    void seedsIdempotentlyThroughRealEvaluationPipeline() {
        var teacher = users.findByNormalizedEmail(DemoDataLoader.TEACHER_EMAIL).orElseThrow();
        assertThat(users.existsByNormalizedEmail(DemoDataLoader.STUDENT1_EMAIL)).isTrue();
        assertThat(users.existsByNormalizedEmail(DemoDataLoader.STUDENT2_EMAIL)).isTrue();

        List<Exam> teacherExams = exams.findByTeacherId(teacher.getId(), Pageable.unpaged()).getContent();
        assertThat(teacherExams).hasSize(1);
        assertThat(teacherExams.get(0).getTitle()).isEqualTo("Operating Systems: Mid-Term");

        List<Question> seededQuestions = questions.findByExamId(teacherExams.get(0).getId(), Pageable.unpaged()).getContent();
        assertThat(seededQuestions).hasSize(3);

        long seededSubs = submissions.findAll().stream()
                .filter(s -> s.getIdempotencyKey().startsWith("demo-sub-"))
                .count();
        assertThat(seededSubs).isEqualTo(8);

        List<Submission> demoSubmissions = submissions.findAll().stream()
                .filter(s -> s.getIdempotencyKey().startsWith("demo-sub-"))
                .toList();
        assertThat(demoSubmissions).allSatisfy(s -> {
            assertThat(s.getStatus()).isEqualTo(SubmissionStatus.DONE);
            assertThat(evaluations.existsBySubmissionId(s.getId())).isTrue();
        });
        assertThat(demoSubmissions.stream().filter(Submission::isInjectionFlag).count()).isGreaterThanOrEqualTo(1);

        long needsReviewCount = demoSubmissions.stream()
                .map(s -> evaluations.findBySubmissionId(s.getId()).orElseThrow())
                .filter(e -> e.getStatus() == EvaluationStatus.NEEDS_REVIEW)
                .count();
        long autoApprovedCount = demoSubmissions.stream()
                .map(s -> evaluations.findBySubmissionId(s.getId()).orElseThrow())
                .filter(e -> e.getStatus() == EvaluationStatus.AUTO_APPROVED)
                .count();
        assertThat(needsReviewCount).isGreaterThanOrEqualTo(3);
        assertThat(autoApprovedCount).isGreaterThanOrEqualTo(3);

        long userCountBefore = users.count();
        long examCountBefore = exams.count();
        long subCountBefore = submissions.count();
        long evalCountBefore = evaluations.count();

        // Calling seed() again must be a complete no-op
        demoDataLoader.seed();

        assertThat(users.count()).isEqualTo(userCountBefore);
        assertThat(exams.count()).isEqualTo(examCountBefore);
        assertThat(submissions.count()).isEqualTo(subCountBefore);
        assertThat(evaluations.count()).isEqualTo(evalCountBefore);
    }
}
