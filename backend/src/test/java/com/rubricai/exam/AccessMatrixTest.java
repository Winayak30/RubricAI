package com.rubricai.exam;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * 401 / 403 matrix for the exam API. Role is checked before ownership, so a wrong role is 403 even for
 * ids that do not exist.
 */
class AccessMatrixTest extends AbstractExamTest {

    private List<Endpoint> everyEndpoint(UUID exam, UUID question, UUID criterion) {
        List<Endpoint> all = new ArrayList<>(idEndpoints(exam, question, criterion));
        all.addAll(collectionEndpoints());
        return all;
    }

    @Test
    void noTokenIs401OnEveryEndpoint() throws Exception {
        UUID any = UUID.randomUUID();
        for (Endpoint e : everyEndpoint(any, any, any)) {
            call(null, e.method(), e.path(), e.body())
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        }
    }

    @Test
    void studentOnTeacherEndpointsIs403() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID exam = createExam(teacher, "Matrix");
        UUID question = createQuestion(teacher, exam);
        createCriterion(teacher, question, "c", 1);
        UUID criterion = createCriterion(teacher, question, "d", 1);

        int checked = 0;
        for (Endpoint e : everyEndpoint(exam, question, criterion)) {
            if (!e.teacherOnly()) {
                continue;
            }
            call(student, e.method(), e.path(), e.body())
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403))
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
            checked++;
        }
        org.assertj.core.api.Assertions.assertThat(checked).isGreaterThanOrEqualTo(9);

        // Nothing was changed by the rejected calls.
        get(teacher, "/api/exams/" + exam).andExpect(jsonPath("$.title").value("Matrix"));
        get(teacher, "/api/questions/" + question + "/criteria").andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void wrongRoleIs403EvenForIdsThatDoNotExist() throws Exception {
        Account student = account("STUDENT");
        UUID missing = UUID.randomUUID();
        for (Endpoint e : everyEndpoint(missing, missing, missing)) {
            if (e.teacherOnly()) {
                call(student, e.method(), e.path(), e.body()).andExpect(status().isForbidden());
            }
        }
    }

    @Test
    void sharedReadEndpointsWorkForBothRoles() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID exam = createExam(teacher, "Open to students");
        UUID question = createQuestion(teacher, exam);

        for (Account who : List.of(teacher, student)) {
            get(who, "/api/exams").andExpect(status().isOk());
            get(who, "/api/exams/" + exam).andExpect(status().isOk());
            get(who, "/api/exams/" + exam + "/questions").andExpect(status().isOk());
            get(who, "/api/questions/" + question).andExpect(status().isOk());
        }
    }

    @Test
    void teacherCallingAStudentOnlyEndpointIs403() throws Exception {
        // ST-3 has no student-only endpoint: the reads above are shared by design (plan section 4) and the
        // student-only POST /submissions arrives in ST-4. The 403 rule in that direction is exercised against
        // the test-profile student-only endpoint, which uses the same @PreAuthorize mechanism. ST-4 adds the
        // real POST /submissions case to its own matrix.
        Account teacher = account("TEACHER");
        get(teacher, "/api/test/student-only").andExpect(status().isForbidden());
    }
}
