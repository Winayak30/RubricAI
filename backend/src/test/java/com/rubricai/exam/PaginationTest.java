package com.rubricai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.rubricai.common.web.PageRequests;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

class PaginationTest extends AbstractExamTest {

    @Test
    void pageSizeIsCappedAt100OnEveryListEndpoint() throws Exception {
        Account t = account("TEACHER");
        Account s = account("STUDENT");
        UUID exam = createExam(t, "Big");
        UUID question = createQuestion(t, exam);

        // Top each list up to 110 rows straight in the database (far faster than the API). The exam already has
        // one question and the teacher already has one exam, so 109 more of each; the question has no criteria yet.
        jdbc.update("insert into questions (exam_id, text, model_answer, max_marks, position) "
                + "select ?, 'Q' || g, 'A', 1, g from generate_series(2, 110) g", exam);
        jdbc.update("insert into rubric_criteria (question_id, description, max_marks, position) "
                + "select ?, 'C' || g, 0.5, g from generate_series(1, 110) g", question);
        jdbc.update("insert into exams (teacher_id, title) select ?, 'E' || g from generate_series(1, 109) g", t.id());

        JsonNode exams = json(get(t, "/api/exams?size=1000").andExpect(status().isOk()));
        assertThat(exams.get("size").asInt()).isEqualTo(100);
        assertThat(exams.get("content").size()).isEqualTo(100);
        assertThat(exams.get("totalElements").asInt()).isEqualTo(110);
        assertThat(exams.get("totalPages").asInt()).isEqualTo(2);

        JsonNode examsAsStudent = json(get(s, "/api/exams?size=1000").andExpect(status().isOk()));
        assertThat(examsAsStudent.get("size").asInt()).isEqualTo(100);
        assertThat(examsAsStudent.get("content").size()).isEqualTo(100);

        for (var url : new String[] {"/api/exams/" + exam + "/questions", "/api/questions/" + question + "/criteria"}) {
            for (Account who : new Account[] {t, s}) {
                if (who == s && url.contains("criteria")) {
                    continue; // students cannot read criteria at all
                }
                JsonNode page = json(get(who, url + "?size=500").andExpect(status().isOk()));
                assertThat(page.get("size").asInt()).as(url).isEqualTo(100);
                assertThat(page.get("content").size()).as(url).isEqualTo(100);
                assertThat(page.get("totalElements").asInt()).as(url).isEqualTo(110);
            }
        }
    }

    @Test
    void smallerSizesAndPagesAreHonouredAndOrdered() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "Paged");
        for (int i = 1; i <= 5; i++) {
            createQuestion(t, exam, questionBody("Question " + i, "A", java.util.List.of(), 1));
        }

        JsonNode first = json(get(t, "/api/exams/" + exam + "/questions?size=2&page=0"));
        JsonNode third = json(get(t, "/api/exams/" + exam + "/questions?size=2&page=2"));
        assertThat(first.get("content")).extracting(n -> n.get("text").asText())
                .containsExactly("Question 1", "Question 2");
        assertThat(third.get("content")).extracting(n -> n.get("text").asText()).containsExactly("Question 5");
        assertThat(first.get("totalPages").asInt()).isEqualTo(3);
        assertThat(first.get("page").asInt()).isZero();
        assertThat(third.get("page").asInt()).isEqualTo(2);
    }

    @Test
    void aClientCannotChooseTheSort() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "Sort");
        createQuestion(t, exam, questionBody("B second?", "A", java.util.List.of(), 1));
        createQuestion(t, exam, questionBody("A first?", "A", java.util.List.of(), 1));

        // Sorting by the embedding column (or any property) is ignored instead of crashing or leaking order.
        JsonNode page = json(get(t, "/api/exams/" + exam + "/questions?sort=modelEmbedding,desc&sort=text,asc")
                .andExpect(status().isOk()));
        assertThat(page.get("content")).extracting(n -> n.get("text").asText())
                .containsExactly("B second?", "A first?");
        get(t, "/api/exams?sort=doesNotExist,asc").andExpect(status().isOk());
    }

    @Test
    void pageRequestsHelperCapsAndFloorsTheSize() {
        Sort sort = Sort.by("position");
        assertThat(PageRequests.of(PageRequest.of(0, 5000), sort).getPageSize()).isEqualTo(100);
        assertThat(PageRequests.of(PageRequest.of(3, 100), sort).getPageSize()).isEqualTo(100);
        assertThat(PageRequests.of(PageRequest.of(3, 7), sort).getPageSize()).isEqualTo(7);
        assertThat(PageRequests.of(PageRequest.of(3, 7), sort).getPageNumber()).isEqualTo(3);
        assertThat(PageRequests.of(PageRequest.of(0, 7), sort).getSort()).isEqualTo(sort);
    }
}
