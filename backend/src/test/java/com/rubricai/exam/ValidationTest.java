package com.rubricai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class ValidationTest extends AbstractExamTest {

    private Account teacher() throws Exception {
        return account("TEACHER");
    }

    // ---- maxMarks ---------------------------------------------------------------------------------------

    @Test
    void questionMaxMarksMustBePositiveAndAMultipleOfHalf() throws Exception {
        Account t = teacher();
        UUID exam = createExam(t, "Marks");
        for (Object bad : new Object[] {0, -1, -0.5, 0.25, 2.3, 2.75, 10.1, 0.0}) {
            call(t, HttpMethod.POST, "/api/exams/" + exam + "/questions",
                    questionBody("Q", "A", List.of(), bad))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.fieldErrors[?(@.field=='maxMarks')]").isNotEmpty());
        }
        for (Object good : new Object[] {0.5, 1, 1.5, 2.0, 10, 99.5}) {
            call(t, HttpMethod.POST, "/api/exams/" + exam + "/questions",
                    questionBody("Q", "A", List.of(), good))
                    .andExpect(status().isCreated());
        }
    }

    @Test
    void missingOrNonNumericMaxMarksIs400() throws Exception {
        Account t = teacher();
        UUID exam = createExam(t, "Marks");
        Map<String, Object> missing = questionBody("Q", "A", List.of(), null);
        call(t, HttpMethod.POST, "/api/exams/" + exam + "/questions", missing)
                .andExpect(status().isBadRequest());
        call(t, HttpMethod.POST, "/api/exams/" + exam + "/questions", questionBody("Q", "A", List.of(), "ten"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void criterionMaxMarksMustBePositiveAndAMultipleOfHalf() throws Exception {
        Account t = teacher();
        UUID question = createQuestion(t, createExam(t, "Marks"));
        for (Object bad : new Object[] {0, -1, 0.3, 1.25, 3.7}) {
            call(t, HttpMethod.POST, "/api/questions/" + question + "/criteria", criterionBody("c", bad))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[?(@.field=='maxMarks')]").isNotEmpty());
        }
        for (Object good : new Object[] {0.5, 1, 2.5}) {
            call(t, HttpMethod.POST, "/api/questions/" + question + "/criteria", criterionBody("c", good))
                    .andExpect(status().isCreated());
        }
    }

    @Test
    void criterionCannotExceedItsQuestionsMarks() throws Exception {
        Account t = teacher();
        UUID question = createQuestion(t, createExam(t, "Cap")); // max 10

        call(t, HttpMethod.POST, "/api/questions/" + question + "/criteria", criterionBody("too big", 10.5))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("maxMarks"));
        // Exactly equal to the question's marks is allowed.
        UUID whole = createCriterion(t, question, "all of it", 10);
        // Updating to more than the question is refused as well.
        call(t, HttpMethod.PUT, "/api/questions/" + question + "/criteria/" + whole, criterionBody("all of it", 11))
                .andExpect(status().isBadRequest());
        get(t, "/api/questions/" + question + "/criteria").andExpect(jsonPath("$.content[0].maxMarks").value(10.0));
    }

    @Test
    void questionMarksCannotDropBelowTheLargestCriterion() throws Exception {
        Account t = teacher();
        UUID question = createQuestion(t, createExam(t, "Shrink"));
        createCriterion(t, question, "big", 6);

        call(t, HttpMethod.PUT, "/api/questions/" + question, questionBody("Q", "A", List.of(), 5))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("maxMarks"));
        call(t, HttpMethod.PUT, "/api/questions/" + question, questionBody("Q", "A", List.of(), 6))
                .andExpect(status().isOk());
    }

    // ---- keywords ---------------------------------------------------------------------------------------

    @Test
    void keywordsAreTrimmedBlanksDroppedAndDeduplicatedIgnoringCase() throws Exception {
        Account t = teacher();
        UUID exam = createExam(t, "Keywords");
        List<String> raw = new ArrayList<>(List.of("  Glucose ", "glucose", "GLUCOSE", "", "   ", "\t", "Light", "light ",
                "Chlorophyll"));
        raw.add(null);

        JsonNode created = json(call(t, HttpMethod.POST, "/api/exams/" + exam + "/questions",
                questionBody("Q", "A", raw, 5)).andExpect(status().isCreated()));

        // First spelling wins, order is kept.
        assertThat(created.get("keywords")).extracting(JsonNode::asText).containsExactly("Glucose", "Light", "Chlorophyll");
        // And it is what was stored.
        UUID id = UUID.fromString(created.get("id").asText());
        assertThat(jdbc.queryForObject("select keywords::text from questions where id = ?", String.class, id))
                .isEqualTo("{Glucose,Light,Chlorophyll}");
    }

    @Test
    void missingKeywordsMeansNone() throws Exception {
        Account t = teacher();
        UUID exam = createExam(t, "No keywords");
        call(t, HttpMethod.POST, "/api/exams/" + exam + "/questions", questionBody("Q", "A", null, 5))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.keywords").isEmpty());
    }

    @Test
    void thirtyKeywordsAreAllowedAndThirtyOneAreNot() throws Exception {
        Account t = teacher();
        UUID exam = createExam(t, "Count");

        call(t, HttpMethod.POST, "/api/exams/" + exam + "/questions", questionBody("Q", "A", keywords(30), 5))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.keywords.length()").value(30));
        call(t, HttpMethod.POST, "/api/exams/" + exam + "/questions", questionBody("Q", "A", keywords(31), 5))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("keywords"));
    }

    @Test
    void theLimitCountsDistinctKeywordsAfterNormalising() throws Exception {
        Account t = teacher();
        UUID exam = createExam(t, "Distinct");
        List<String> noisy = new ArrayList<>(keywords(30));
        noisy.addAll(keywords(30).stream().map(String::toUpperCase).toList()); // 60 entries, 30 distinct
        noisy.add("   ");

        call(t, HttpMethod.POST, "/api/exams/" + exam + "/questions", questionBody("Q", "A", noisy, 5))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.keywords.length()").value(30));
    }

    @Test
    void keywordLengthLimitIs100Characters() throws Exception {
        Account t = teacher();
        UUID exam = createExam(t, "Length");
        call(t, HttpMethod.POST, "/api/exams/" + exam + "/questions",
                questionBody("Q", "A", List.of("k".repeat(100)), 5)).andExpect(status().isCreated());
        call(t, HttpMethod.POST, "/api/exams/" + exam + "/questions",
                questionBody("Q", "A", List.of("k".repeat(101)), 5))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("keywords"));
        // Padding does not count: it is trimmed before the length check.
        call(t, HttpMethod.POST, "/api/exams/" + exam + "/questions",
                questionBody("Q", "A", List.of("  " + "k".repeat(100) + "  "), 5)).andExpect(status().isCreated());
    }

    @Test
    void keywordRulesApplyOnUpdateToo() throws Exception {
        Account t = teacher();
        UUID question = createQuestion(t, createExam(t, "Update"));
        call(t, HttpMethod.PUT, "/api/questions/" + question, questionBody("Q", "A", keywords(31), 5))
                .andExpect(status().isBadRequest());
        call(t, HttpMethod.PUT, "/api/questions/" + question, questionBody("Q", "A", List.of(" A ", "a", "b"), 5))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keywords.length()").value(2));
    }

    // ---- lengths and blanks -----------------------------------------------------------------------------

    @Test
    void titleLimits() throws Exception {
        Account t = teacher();
        call(t, HttpMethod.POST, "/api/exams", examBody("x".repeat(200))).andExpect(status().isCreated());
        call(t, HttpMethod.POST, "/api/exams", examBody("x".repeat(201)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("title"));
        call(t, HttpMethod.POST, "/api/exams", examBody("   ")).andExpect(status().isBadRequest());
        call(t, HttpMethod.POST, "/api/exams", Map.of()).andExpect(status().isBadRequest());
        UUID exam = createExam(t, "ok");
        call(t, HttpMethod.PUT, "/api/exams/" + exam, examBody("x".repeat(201))).andExpect(status().isBadRequest());
    }

    @Test
    void questionTextAndModelAnswerLimits() throws Exception {
        Account t = teacher();
        UUID exam = createExam(t, "Texts");
        String url = "/api/exams/" + exam + "/questions";

        call(t, HttpMethod.POST, url, questionBody("t".repeat(5000), "a".repeat(10000), List.of(), 1))
                .andExpect(status().isCreated());
        call(t, HttpMethod.POST, url, questionBody("t".repeat(5001), "A", List.of(), 1))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("text"));
        call(t, HttpMethod.POST, url, questionBody("Q", "a".repeat(10001), List.of(), 1))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("modelAnswer"));
        call(t, HttpMethod.POST, url, questionBody(" ", "A", List.of(), 1)).andExpect(status().isBadRequest());
        call(t, HttpMethod.POST, url, questionBody("Q", "", List.of(), 1)).andExpect(status().isBadRequest());
    }

    @Test
    void criterionDescriptionLimits() throws Exception {
        Account t = teacher();
        UUID question = createQuestion(t, createExam(t, "Desc"));
        String url = "/api/questions/" + question + "/criteria";
        call(t, HttpMethod.POST, url, criterionBody("d".repeat(1000), 1)).andExpect(status().isCreated());
        call(t, HttpMethod.POST, url, criterionBody("d".repeat(1001), 1))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("description"));
        call(t, HttpMethod.POST, url, criterionBody("  ", 1)).andExpect(status().isBadRequest());
    }

    @Test
    void malformedJsonIs400InTheApiErrorFormat() throws Exception {
        Account t = teacher();
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/exams")
                        .header("Authorization", "Bearer " + t.token())
                        .contentType("application/json").content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    private static List<String> keywords(int count) {
        List<String> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add("keyword-" + i);
        }
        return list;
    }
}
