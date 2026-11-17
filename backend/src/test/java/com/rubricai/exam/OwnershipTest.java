package com.rubricai.exam;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/** A teacher asking for another teacher's exam, question or criterion gets 404 (not 403) on every endpoint. */
class OwnershipTest extends AbstractExamTest {

    @Test
    void anotherTeachersResourceIs404OnEveryEndpoint() throws Exception {
        Account owner = account("TEACHER");
        Account intruder = account("TEACHER");
        UUID exam = createExam(owner, "Owner's exam");
        UUID question = createQuestion(owner, exam);
        UUID criterion = createCriterion(owner, question, "Mentions glucose", 2);

        for (Endpoint endpoint : idEndpoints(exam, question, criterion)) {
            call(intruder, endpoint.method(), endpoint.path(), endpoint.body())
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404))
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                    .andExpect(jsonPath("$.fieldErrors").isArray());
        }

        // The intruder changed nothing: everything is exactly as the owner left it.
        get(owner, "/api/exams/" + exam).andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Owner's exam"));
        get(owner, "/api/questions/" + question).andExpect(status().isOk());
        get(owner, "/api/questions/" + question + "/criteria")
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].description").value("Mentions glucose"));
        get(owner, "/api/exams/" + exam + "/questions").andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void notYoursLooksExactlyLikeDoesNotExist() throws Exception {
        Account owner = account("TEACHER");
        Account intruder = account("TEACHER");
        UUID exam = createExam(owner, "Hidden");
        UUID question = createQuestion(owner, exam);

        // Same status, code and message whether the id is real-but-foreign or random, so ids cannot be probed.
        String foreign = raw(get(intruder, "/api/questions/" + question).andExpect(status().isNotFound()));
        String missing = raw(get(intruder, "/api/questions/" + UUID.randomUUID()).andExpect(status().isNotFound()));
        org.assertj.core.api.Assertions.assertThat(objectMapper.readTree(foreign).get("message"))
                .isEqualTo(objectMapper.readTree(missing).get("message"));

        String foreignExam = raw(get(intruder, "/api/exams/" + exam).andExpect(status().isNotFound()));
        String missingExam = raw(get(intruder, "/api/exams/" + UUID.randomUUID()).andExpect(status().isNotFound()));
        org.assertj.core.api.Assertions.assertThat(objectMapper.readTree(foreignExam).get("message"))
                .isEqualTo(objectMapper.readTree(missingExam).get("message"));
    }

    @Test
    void ownerGetsAnswerEvenWithTheRightIdsOnTheirOwnData() throws Exception {
        Account owner = account("TEACHER");
        UUID exam = createExam(owner, "Mine");
        UUID question = createQuestion(owner, exam);
        UUID criterion = createCriterion(owner, question, "c", 1);

        for (Endpoint endpoint : idEndpoints(exam, question, criterion)) {
            if (endpoint.method() == HttpMethod.DELETE) {
                continue; // deletes are covered by the lifecycle tests; they would break the later endpoints here
            }
            call(owner, endpoint.method(), endpoint.path(), endpoint.body())
                    .andExpect(status().is2xxSuccessful());
        }
    }

    @Test
    void aCriterionIdFromAnotherQuestionIs404EvenForTheOwner() throws Exception {
        Account teacher = account("TEACHER");
        UUID exam = createExam(teacher, "Two questions");
        UUID first = createQuestion(teacher, exam);
        UUID second = createQuestion(teacher, exam);
        UUID criterionOfFirst = createCriterion(teacher, first, "Belongs to first", 2);

        call(teacher, HttpMethod.PUT, "/api/questions/" + second + "/criteria/" + criterionOfFirst,
                criterionBody("Hijack", 1)).andExpect(status().isNotFound());
        call(teacher, HttpMethod.DELETE, "/api/questions/" + second + "/criteria/" + criterionOfFirst, null)
                .andExpect(status().isNotFound());
        get(teacher, "/api/questions/" + first + "/criteria").andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].description").value("Belongs to first"));
    }

    @Test
    void ownershipIsCheckedBeforeTheSubmissionLock() throws Exception {
        Account owner = account("TEACHER");
        Account intruder = account("TEACHER");
        UUID exam = createExam(owner, "Locked");
        UUID question = createQuestion(owner, exam);
        org.mockito.Mockito.when(guard.hasSubmissions(question)).thenReturn(true);
        org.mockito.Mockito.when(guard.hasSubmissionsForExam(exam)).thenReturn(true);

        // 404, not 409: a stranger must not learn that the question has submissions.
        call(intruder, HttpMethod.DELETE, "/api/questions/" + question, null).andExpect(status().isNotFound());
        call(intruder, HttpMethod.DELETE, "/api/exams/" + exam, null).andExpect(status().isNotFound());
        call(intruder, HttpMethod.POST, "/api/questions/" + question + "/criteria", criterionBody("x", 1))
                .andExpect(status().isNotFound());
    }
}
