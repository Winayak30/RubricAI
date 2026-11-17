package com.rubricai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/**
 * With a guard that reports submissions, every locked operation is 409 and changes nothing. The real guard
 * arrives in ST-4; here it is a Mockito stub (see {@link AbstractExamTest}).
 */
class SubmissionLockTest extends AbstractExamTest {

    @Test
    void deleteExamIs409() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "Locked exam");
        createQuestion(t, exam);
        when(guard.hasSubmissionsForExam(exam)).thenReturn(true);

        call(t, HttpMethod.DELETE, "/api/exams/" + exam, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        get(t, "/api/exams/" + exam).andExpect(status().isOk());
        get(t, "/api/exams/" + exam + "/questions").andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void deleteQuestionIs409() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "Locked question");
        UUID question = createQuestion(t, exam);
        when(guard.hasSubmissions(question)).thenReturn(true);

        call(t, HttpMethod.DELETE, "/api/questions/" + question, null)
                .andExpect(status().isConflict());
        get(t, "/api/questions/" + question).andExpect(status().isOk());
    }

    @Test
    void createUpdateAndDeleteCriterionAreAll409() throws Exception {
        Account t = account("TEACHER");
        UUID question = createQuestion(t, createExam(t, "Locked rubric"));
        UUID criterion = createCriterion(t, question, "Original", 2);
        when(guard.hasSubmissions(question)).thenReturn(true);

        String base = "/api/questions/" + question + "/criteria";
        call(t, HttpMethod.POST, base, criterionBody("New", 1)).andExpect(status().isConflict());
        call(t, HttpMethod.PUT, base + "/" + criterion, criterionBody("Edited", 1)).andExpect(status().isConflict());
        call(t, HttpMethod.DELETE, base + "/" + criterion, null).andExpect(status().isConflict());

        // Unchanged, and reading is still allowed.
        get(t, base).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].description").value("Original"))
                .andExpect(jsonPath("$.content[0].maxMarks").value(2.0));
    }

    @Test
    void updateQuestionIs409WhenTextOrMarksChange() throws Exception {
        Account t = account("TEACHER");
        UUID question = createQuestion(t, createExam(t, "Locked update"));
        when(guard.hasSubmissions(question)).thenReturn(true);
        String url = "/api/questions/" + question;

        call(t, HttpMethod.PUT, url, questionBody("Different text", validQuestion().get("modelAnswer").toString(),
                List.of("chlorophyll", "glucose"), 10)).andExpect(status().isConflict());
        call(t, HttpMethod.PUT, url, questionBody(validQuestion().get("text").toString(),
                validQuestion().get("modelAnswer").toString(), List.of("chlorophyll", "glucose"), 12))
                .andExpect(status().isConflict());

        get(t, url).andExpect(jsonPath("$.text").value("What is photosynthesis?"))
                .andExpect(jsonPath("$.maxMarks").value(10.0));
    }

    @Test
    void updateQuestionStillWorksWhenOnlyAnswerKeyOrKeywordsChange() throws Exception {
        Account t = account("TEACHER");
        UUID question = createQuestion(t, createExam(t, "Locked but editable"));
        when(guard.hasSubmissions(question)).thenReturn(true);

        // Text and marks are the same (10 and 10.0 are equal), only the model answer and keywords differ.
        call(t, HttpMethod.PUT, "/api/questions/" + question,
                questionBody("What is photosynthesis?", "A refined model answer.", List.of("light"), 10.0))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modelAnswer").value("A refined model answer."))
                .andExpect(jsonPath("$.keywords[0]").value("light"));
    }

    @Test
    void nothingIsLockedWhenThereAreNoSubmissions() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "Free");
        UUID question = createQuestion(t, exam);
        UUID criterion = createCriterion(t, question, "c", 1);
        String base = "/api/questions/" + question + "/criteria";

        call(t, HttpMethod.PUT, base + "/" + criterion, criterionBody("c2", 2)).andExpect(status().isOk());
        call(t, HttpMethod.DELETE, base + "/" + criterion, null).andExpect(status().isNoContent());
        call(t, HttpMethod.PUT, "/api/questions/" + question, questionBody("New text", "A", List.of(), 7))
                .andExpect(status().isOk());
        call(t, HttpMethod.DELETE, "/api/questions/" + question, null).andExpect(status().isNoContent());
        call(t, HttpMethod.DELETE, "/api/exams/" + exam, null).andExpect(status().isNoContent());
    }

    @Test
    void theDefaultGuardNeverLocksAnything() {
        QuestionSubmissionGuard defaultGuard = new DefaultQuestionSubmissionGuard();
        assertThat(defaultGuard.hasSubmissions(UUID.randomUUID())).isFalse();
        assertThat(defaultGuard.hasSubmissionsForExam(UUID.randomUUID())).isFalse();
    }
}
