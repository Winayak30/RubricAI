package com.rubricai.exam;

import com.rubricai.auth.security.AuthenticatedUser;
import com.rubricai.auth.security.Ownership;
import com.rubricai.exam.exam.Exam;
import com.rubricai.exam.exam.ExamRepository;
import com.rubricai.exam.question.Question;
import com.rubricai.exam.question.QuestionRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Loads an exam or question <em>and</em> proves the caller owns it, in one step. Every teacher
 * operation goes through here, so "another teacher's resource is a 404" is decided in one place and
 * cannot be forgotten by a new endpoint. A question belongs to the teacher who owns its exam.
 *
 * <p>The 404 message names the resource the caller asked for ("Question not found"), whether it is
 * missing or someone else's, so the two cases cannot be told apart.
 */
@Component
public class ExamAccess {

    private final ExamRepository exams;
    private final QuestionRepository questions;

    public ExamAccess(ExamRepository exams, QuestionRepository questions) {
        this.exams = exams;
        this.questions = questions;
    }

    @Transactional(readOnly = true)
    public Exam requireOwnedExam(UUID examId, AuthenticatedUser caller) {
        Exam exam = exams.findById(examId).orElseThrow(() -> Ownership.notFound("Exam"));
        Ownership.requireOwner(exam.getTeacherId(), caller, "Exam");
        return exam;
    }

    @Transactional(readOnly = true)
    public Question requireOwnedQuestion(UUID questionId, AuthenticatedUser caller) {
        Question question = questions.findById(questionId).orElseThrow(() -> Ownership.notFound("Question"));
        requireQuestionOwner(question, caller);
        return question;
    }

    /**
     * Same as {@link #requireOwnedQuestion} but takes a row lock ({@code FOR UPDATE}) and must run inside
     * the caller's transaction. Used by every write to a question or its criteria, so two concurrent edits
     * cannot interleave their "is it locked?" check and their write. The lock is taken first on purpose:
     * reading before locking could hand back stale state.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Question requireOwnedQuestionLocked(UUID questionId, AuthenticatedUser caller) {
        Question question = questions.lockById(questionId).orElseThrow(() -> Ownership.notFound("Question"));
        requireQuestionOwner(question, caller);
        return question;
    }

    private void requireQuestionOwner(Question question, AuthenticatedUser caller) {
        UUID teacherId = exams.findById(question.getExamId())
                .map(Exam::getTeacherId)
                .orElseThrow(() -> Ownership.notFound("Question"));
        Ownership.requireOwner(teacherId, caller, "Question");
    }
}
