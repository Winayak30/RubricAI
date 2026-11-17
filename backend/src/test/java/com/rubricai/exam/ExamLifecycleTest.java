package com.rubricai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class ExamLifecycleTest extends AbstractExamTest {

    @Test
    void createReturns201WithLocationAndBody() throws Exception {
        Account t = account("TEACHER");
        var result = call(t, HttpMethod.POST, "/api/exams", examBody("Biology midterm"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Biology midterm"))
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andReturn();
        String id = objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/api/exams/" + id);
    }

    @Test
    void updateRenamesTheExam() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "Before");
        call(t, HttpMethod.PUT, "/api/exams/" + exam, examBody("After"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("After"));
        get(t, "/api/exams/" + exam).andExpect(jsonPath("$.title").value("After"));
    }

    @Test
    void newQuestionsGetTheNextPositionAndListsSortByIt() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "Positions");
        List<UUID> ids = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            ids.add(createQuestion(t, exam, questionBody("Question " + i, "A", List.of(), 1)));
        }

        JsonNode page = json(get(t, "/api/exams/" + exam + "/questions"));
        for (int i = 0; i < 4; i++) {
            assertThat(page.get("content").get(i).get("id").asText()).isEqualTo(ids.get(i).toString());
            assertThat(page.get("content").get(i).get("position").asInt()).isEqualTo(i + 1);
        }

        // Positions are not reused after a delete: the next question goes after the current last one.
        call(t, HttpMethod.DELETE, "/api/questions/" + ids.get(1), null).andExpect(status().isNoContent());
        UUID fifth = createQuestion(t, exam, questionBody("Question 5", "A", List.of(), 1));
        JsonNode after = json(get(t, "/api/exams/" + exam + "/questions"));
        assertThat(after.get("content")).extracting(n -> n.get("position").asInt()).containsExactly(1, 3, 4, 5);
        assertThat(after.get("content").get(3).get("id").asText()).isEqualTo(fifth.toString());
    }

    @Test
    void studentsSeeQuestionsInPositionOrderToo() throws Exception {
        Account t = account("TEACHER");
        Account s = account("STUDENT");
        UUID exam = createExam(t, "Student order");
        createQuestion(t, exam, questionBody("First", "A", List.of(), 1));
        createQuestion(t, exam, questionBody("Second", "A", List.of(), 1));
        createQuestion(t, exam, questionBody("Third", "A", List.of(), 1));

        get(s, "/api/exams/" + exam + "/questions")
                .andExpect(jsonPath("$.content[0].text").value("First"))
                .andExpect(jsonPath("$.content[1].text").value("Second"))
                .andExpect(jsonPath("$.content[2].text").value("Third"));
    }

    @Test
    void criteriaGetPositionsAndListBySortedPosition() throws Exception {
        Account t = account("TEACHER");
        UUID question = createQuestion(t, createExam(t, "Criteria order"));
        createCriterion(t, question, "alpha", 1);
        createCriterion(t, question, "bravo", 1);
        createCriterion(t, question, "charlie", 1);

        get(t, "/api/questions/" + question + "/criteria")
                .andExpect(jsonPath("$.content[0].description").value("alpha"))
                .andExpect(jsonPath("$.content[0].position").value(1))
                .andExpect(jsonPath("$.content[1].description").value("bravo"))
                .andExpect(jsonPath("$.content[2].description").value("charlie"))
                .andExpect(jsonPath("$.content[2].position").value(3));
    }

    @Test
    void teacherListShowsOnlyOwnExamsAndStudentListShowsAll() throws Exception {
        Account a = account("TEACHER");
        Account b = account("TEACHER");
        Account student = account("STUDENT");
        UUID examA1 = createExam(a, "A one");
        UUID examA2 = createExam(a, "A two");
        UUID examB = createExam(b, "B one");

        JsonNode asA = json(get(a, "/api/exams?size=100"));
        List<String> idsA = new ArrayList<>();
        asA.get("content").forEach(n -> idsA.add(n.get("id").asText()));
        assertThat(idsA).contains(examA1.toString(), examA2.toString()).doesNotContain(examB.toString());
        assertThat(asA.get("totalElements").asInt()).isEqualTo(2); // fresh teacher: exactly their own two

        JsonNode asB = json(get(b, "/api/exams"));
        assertThat(asB.get("totalElements").asInt()).isEqualTo(1);
        assertThat(asB.get("content").get(0).get("id").asText()).isEqualTo(examB.toString());

        // A student sees every teacher's exams (at least these three; other test classes add more).
        JsonNode asStudent = json(get(student, "/api/exams?size=100"));
        assertThat(asStudent.get("totalElements").asInt()).isGreaterThanOrEqualTo(3);
        List<String> idsStudent = new ArrayList<>();
        int page = 0;
        JsonNode current = asStudent;
        while (true) {
            current.get("content").forEach(n -> idsStudent.add(n.get("id").asText()));
            if (++page >= current.get("totalPages").asInt()) {
                break;
            }
            current = json(get(student, "/api/exams?size=100&page=" + page));
        }
        assertThat(idsStudent).contains(examA1.toString(), examA2.toString(), examB.toString());
    }

    @Test
    void deletingAnExamCascadesToQuestionsAndCriteria() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "Cascade");
        UUID q1 = createQuestion(t, exam);
        UUID q2 = createQuestion(t, exam);
        UUID c1 = createCriterion(t, q1, "c1", 5);
        UUID c2 = createCriterion(t, q1, "c2", 5);
        UUID c3 = createCriterion(t, q2, "c3", 5);

        // A second exam must be untouched.
        UUID otherExam = createExam(t, "Bystander");
        UUID otherQuestion = createQuestion(t, otherExam);
        createCriterion(t, otherQuestion, "keep me", 1);

        assertThat(count("questions", "exam_id", exam)).isEqualTo(2);
        call(t, HttpMethod.DELETE, "/api/exams/" + exam, null).andExpect(status().isNoContent());

        assertThat(count("exams", "id", exam)).isZero();
        assertThat(count("questions", "exam_id", exam)).isZero();
        for (UUID criterion : List.of(c1, c2, c3)) {
            assertThat(count("rubric_criteria", "id", criterion)).isZero();
        }
        get(t, "/api/exams/" + exam).andExpect(status().isNotFound());
        get(t, "/api/questions/" + q1).andExpect(status().isNotFound());

        assertThat(count("questions", "id", otherQuestion)).isEqualTo(1);
        assertThat(count("rubric_criteria", "question_id", otherQuestion)).isEqualTo(1);
    }

    @Test
    void deletingAQuestionRemovesItsCriteriaOnly() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "Q delete");
        UUID q1 = createQuestion(t, exam);
        UUID q2 = createQuestion(t, exam);
        createCriterion(t, q1, "gone", 5);
        createCriterion(t, q2, "stays", 5);

        call(t, HttpMethod.DELETE, "/api/questions/" + q1, null).andExpect(status().isNoContent());

        assertThat(count("rubric_criteria", "question_id", q1)).isZero();
        assertThat(count("rubric_criteria", "question_id", q2)).isEqualTo(1);
        get(t, "/api/exams/" + exam).andExpect(status().isOk());
    }

    @Test
    void questionsOfAMissingExamAre404ForBothRoles() throws Exception {
        Account t = account("TEACHER");
        Account s = account("STUDENT");
        UUID missing = UUID.randomUUID();
        get(t, "/api/exams/" + missing + "/questions").andExpect(status().isNotFound());
        get(s, "/api/exams/" + missing + "/questions").andExpect(status().isNotFound());
        get(s, "/api/exams/" + missing).andExpect(status().isNotFound());
        get(s, "/api/questions/" + missing).andExpect(status().isNotFound());
    }

    @Test
    void invalidPathIdIs400() throws Exception {
        Account t = account("TEACHER");
        get(t, "/api/exams/not-a-uuid").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    private int count(String table, String column, UUID id) {
        return jdbc.queryForObject("select count(*) from " + table + " where " + column + " = ?", Integer.class, id);
    }
}
