package com.rubricai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/**
 * The answer key must never reach a student, and the embedding must never reach anyone. Asserted on the
 * parsed JSON (every field name at every depth) and on the raw text (the secret values themselves), so
 * a renamed or nested field cannot slip through.
 */
class AnswerKeyLeakTest extends AbstractExamTest {

    private static final String SECRET_ANSWER = "ZEBRA-SECRET-MODEL-ANSWER-7731";
    private static final String SECRET_KEYWORD = "quokka-secret-keyword-9942";

    private static final Set<String> KEY_FIELDS = Set.of("modelAnswer", "model_answer", "keywords", "keyword");
    private static final Set<String> EMBEDDING_FIELDS = Set.of("embedding", "modelEmbedding", "model_embedding");

    @Test
    void studentResponsesContainNoAnswerKeyAndNoEmbedding() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID exam = createExam(teacher, "Visibility");
        UUID question = createQuestion(teacher, exam,
                questionBody("What is a quokka?", SECRET_ANSWER, List.of(SECRET_KEYWORD, "marsupial"), 6));
        createCriterion(teacher, question, "Names the animal", 3);

        List<String> studentBodies = new ArrayList<>();
        studentBodies.add(raw(get(student, "/api/exams")));
        studentBodies.add(raw(get(student, "/api/exams/" + exam)));
        studentBodies.add(raw(get(student, "/api/exams/" + exam + "/questions")));
        studentBodies.add(raw(get(student, "/api/questions/" + question)));

        for (String body : studentBodies) {
            JsonNode tree = objectMapper.readTree(body);
            assertThat(fieldNames(tree)).doesNotContainAnyElementsOf(KEY_FIELDS).doesNotContainAnyElementsOf(EMBEDDING_FIELDS);
            assertThat(body).doesNotContain(SECRET_ANSWER).doesNotContain(SECRET_KEYWORD).doesNotContain("marsupial");
            // No rubric information either: criteria and the completeness flags are the teacher's.
            assertThat(fieldNames(tree)).doesNotContain("rubricComplete", "rubricMarksTotal", "description");
        }
    }

    @Test
    void studentQuestionHasExactlyIdTextAndMaxMarks() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID exam = createExam(teacher, "Shape");
        UUID question = createQuestion(teacher, exam, questionBody("Name one planet.", SECRET_ANSWER, List.of("earth"), 2.5));

        JsonNode single = objectMapper.readTree(raw(get(student, "/api/questions/" + question).andExpect(status().isOk())));
        assertThat(fieldNames(single)).containsExactlyInAnyOrder("id", "text", "maxMarks");
        assertThat(single.get("id").asText()).isEqualTo(question.toString());
        assertThat(single.get("text").asText()).isEqualTo("Name one planet.");
        assertThat(single.get("maxMarks").decimalValue()).isEqualByComparingTo("2.5");

        JsonNode listed = objectMapper.readTree(raw(get(student, "/api/exams/" + exam + "/questions")));
        assertThat(fieldNames(listed.get("content").get(0))).containsExactlyInAnyOrder("id", "text", "maxMarks");
    }

    @Test
    void studentExamHasNoTeacherFields() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID exam = createExam(teacher, "Public shape");

        JsonNode single = objectMapper.readTree(raw(get(student, "/api/exams/" + exam)));
        assertThat(fieldNames(single)).containsExactlyInAnyOrder("id", "title");
        assertThat(raw(get(student, "/api/exams/" + exam))).doesNotContain(teacher.id().toString());
    }

    @Test
    void noResponseEverContainsTheEmbedding() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID exam = createExam(teacher, "No vectors");

        List<String> everything = new ArrayList<>();
        everything.add(raw(call(teacher, HttpMethod.POST, "/api/exams/" + exam + "/questions", validQuestion())
                .andExpect(status().isCreated())));
        UUID question = createQuestion(teacher, exam);
        everything.add(raw(call(teacher, HttpMethod.PUT, "/api/questions/" + question,
                questionBody("Changed", "A completely different model answer", List.of("x"), 4))));
        everything.add(raw(get(teacher, "/api/exams/" + exam + "/questions")));
        everything.add(raw(get(teacher, "/api/questions/" + question)));
        everything.add(raw(get(teacher, "/api/exams")));
        everything.add(raw(get(teacher, "/api/exams/" + exam)));
        everything.add(raw(get(student, "/api/exams/" + exam + "/questions")));
        everything.add(raw(get(student, "/api/questions/" + question)));

        // The embedding really is stored, so a response that serialised the entity would show it.
        assertThat(jdbc.queryForObject("select model_embedding is not null from questions where id = ?",
                Boolean.class, question)).isTrue();

        for (String body : everything) {
            assertThat(fieldNames(objectMapper.readTree(body))).doesNotContainAnyElementsOf(EMBEDDING_FIELDS);
            // A 1536-number array would be at least this long; none of the responses come close.
            assertThat(body.length()).isLessThan(20_000);
            assertThat(body).doesNotContain("0.0,0.0,0.0,0.0").doesNotMatch("(?s).*\\[(-?\\d\\.\\d+(E-?\\d+)?,){50,}.*");
        }
    }

    @Test
    void teacherViewKeepsTheAnswerKeyButNotTheEmbedding() throws Exception {
        Account teacher = account("TEACHER");
        UUID exam = createExam(teacher, "Teacher view");
        UUID question = createQuestion(teacher, exam,
                questionBody("Q", SECRET_ANSWER, List.of(SECRET_KEYWORD), 6));

        JsonNode view = objectMapper.readTree(raw(get(teacher, "/api/questions/" + question)));
        assertThat(view.get("modelAnswer").asText()).isEqualTo(SECRET_ANSWER);
        assertThat(view.get("keywords").get(0).asText()).isEqualTo(SECRET_KEYWORD);
        assertThat(fieldNames(view)).doesNotContainAnyElementsOf(EMBEDDING_FIELDS);
    }

    @Test
    void criteriaResponsesContainNoEmbeddingEither() throws Exception {
        Account teacher = account("TEACHER");
        UUID question = createQuestion(teacher, createExam(teacher, "Criteria"));
        createCriterion(teacher, question, "c", 1);
        String body = raw(get(teacher, "/api/questions/" + question + "/criteria").andExpect(jsonPath("$.totalElements").value(1)));
        assertThat(fieldNames(objectMapper.readTree(body))).doesNotContainAnyElementsOf(EMBEDDING_FIELDS);
    }

    /** Every field name at every depth. */
    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        collect(node, names);
        return names;
    }

    private static void collect(JsonNode node, List<String> names) {
        if (node.isObject()) {
            for (Iterator<String> it = node.fieldNames(); it.hasNext(); ) {
                String name = it.next();
                names.add(name);
                collect(node.get(name), names);
            }
        } else if (node.isArray()) {
            node.forEach(child -> collect(child, names));
        }
    }
}
