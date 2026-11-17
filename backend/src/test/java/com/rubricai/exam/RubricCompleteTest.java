package com.rubricai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rubricai.exam.rubric.RubricService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

class RubricCompleteTest extends AbstractExamTest {

    @Autowired
    private RubricService rubricService;

    private void expectRubric(Account t, UUID question, boolean complete, double total) throws Exception {
        get(t, "/api/questions/" + question)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rubricComplete").value(complete))
                .andExpect(jsonPath("$.rubricMarksTotal").value(total));
        assertThat(rubricService.isComplete(question)).isEqualTo(complete);
    }

    @Test
    void rubricCompleteFlipsAsCriteriaAreAddedAndRemoved() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "Rubric");
        UUID question = createQuestion(t, exam); // 10 marks

        expectRubric(t, question, false, 0.0);               // no criteria yet

        UUID a = createCriterion(t, question, "Definition", 4);
        expectRubric(t, question, false, 4.0);               // adding is not blocked while the sum is short

        UUID b = createCriterion(t, question, "Example", 3.5);
        expectRubric(t, question, false, 7.5);

        UUID c = createCriterion(t, question, "Reasoning", 2.5);
        expectRubric(t, question, true, 10.0);               // sum == question marks

        call(t, HttpMethod.DELETE, "/api/questions/" + question + "/criteria/" + b, null)
                .andExpect(status().isNoContent());
        expectRubric(t, question, false, 6.5);               // removing flips it back

        UUID d = createCriterion(t, question, "Replacement", 3.5);
        expectRubric(t, question, true, 10.0);

        // Editing a criterion moves the total too.
        call(t, HttpMethod.PUT, "/api/questions/" + question + "/criteria/" + a, criterionBody("Definition", 3))
                .andExpect(status().isOk());
        expectRubric(t, question, false, 9.0);

        assertThat(List.of(a, b, c, d)).doesNotHaveDuplicates();
    }

    @Test
    void theSumMayTemporarilyExceedTheQuestionMarksWhileEditing() throws Exception {
        // Not enforced while the teacher builds the rubric: only per-criterion <= question marks is.
        Account t = account("TEACHER");
        UUID question = createQuestion(t, createExam(t, "Over"));
        createCriterion(t, question, "one", 8);
        createCriterion(t, question, "two", 8);

        expectRubric(t, question, false, 16.0);
    }

    @Test
    void changingTheQuestionMarksChangesCompleteness() throws Exception {
        Account t = account("TEACHER");
        UUID question = createQuestion(t, createExam(t, "Marks change"));
        createCriterion(t, question, "all", 10);
        expectRubric(t, question, true, 10.0);

        call(t, HttpMethod.PUT, "/api/questions/" + question,
                questionBody("What is photosynthesis?", "Answer.", List.of(), 12)).andExpect(status().isOk());
        expectRubric(t, question, false, 10.0);
    }

    @Test
    void questionListShowsTheFlagsForEachQuestion() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "List flags");
        UUID complete = createQuestion(t, exam, questionBody("Q1", "A", List.of(), 4));
        UUID partial = createQuestion(t, exam, questionBody("Q2", "A", List.of(), 4));
        createQuestion(t, exam, questionBody("Q3", "A", List.of(), 4));
        createCriterion(t, complete, "x", 4);
        createCriterion(t, partial, "y", 1);

        get(t, "/api/exams/" + exam + "/questions")
                .andExpect(jsonPath("$.content[0].rubricComplete").value(true))
                .andExpect(jsonPath("$.content[0].rubricMarksTotal").value(4.0))
                .andExpect(jsonPath("$.content[1].rubricComplete").value(false))
                .andExpect(jsonPath("$.content[1].rubricMarksTotal").value(1.0))
                .andExpect(jsonPath("$.content[2].rubricComplete").value(false))
                .andExpect(jsonPath("$.content[2].rubricMarksTotal").value(0.0));
    }

    @Test
    void isCompleteForUnknownQuestionIs404() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> rubricService.isComplete(UUID.randomUUID()))
                .isInstanceOf(com.rubricai.common.error.NotFoundException.class);
    }

    @Test
    void completenessComparesNumbersNotScales() {
        assertThat(RubricService.isComplete(new java.math.BigDecimal("10.0"), new java.math.BigDecimal("10")))
                .isTrue();
        assertThat(RubricService.isComplete(new java.math.BigDecimal("10.0"), new java.math.BigDecimal("9.5")))
                .isFalse();
        assertThat(RubricService.isComplete(new java.math.BigDecimal("10.0"), null)).isFalse();
    }
}
