package com.rubricai.submission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rubricai.auth.AbstractAuthTest;
import com.rubricai.exam.QuestionSubmissionGuard;
import com.rubricai.submission.dto.SubmissionRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles({"test", "mock"})
class DatabaseQuestionSubmissionGuardTest extends AbstractAuthTest {

    @Autowired
    private QuestionSubmissionGuard guard;

    private record Account(UUID id, String token) {
    }

    private Account account(String role) throws Exception {
        String email = uniqueEmail();
        UUID id = UUID.fromString(json(register(email, PASSWORD, role)).get("id").asText());
        String token = json(login(email, PASSWORD)).get("accessToken").asText();
        return new Account(id, token);
    }

    @Test
    void realGuardBlocksEditsAndDeletesOnceSubmissionExists() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");

        // Create exam
        String examRes = mockMvc.perform(post("/api/exams")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("title", "Physics 101"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID examId = UUID.fromString(objectMapper.readTree(examRes).get("id").asText());

        // Create question (10 marks)
        Map<String, Object> questionBody = new LinkedHashMap<>();
        questionBody.put("text", "State Newton's first law.");
        questionBody.put("modelAnswer", "An object remains at rest or in uniform motion unless acted on by a force.");
        questionBody.put("keywords", List.of("inertia", "force"));
        questionBody.put("maxMarks", 10.0);

        String questionRes = mockMvc.perform(post("/api/exams/" + examId + "/questions")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(questionBody)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID questionId = UUID.fromString(objectMapper.readTree(questionRes).get("id").asText());

        // Add criterion (10 marks)
        Map<String, Object> criterionBody = Map.of("description", "Correct definition of inertia", "maxMarks", 10.0);
        String criterionRes = mockMvc.perform(post("/api/questions/" + questionId + "/criteria")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(criterionBody)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID criterionId = UUID.fromString(objectMapper.readTree(criterionRes).get("id").asText());

        // Before submissions: guard reports false
        assertThat(guard.hasSubmissions(questionId)).isFalse();
        assertThat(guard.hasSubmissionsForExam(examId)).isFalse();

        // Student submits answer
        mockMvc.perform(post("/api/submissions")
                        .header("Authorization", "Bearer " + student.token())
                        .header("Idempotency-Key", "guard-test-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmissionRequest(questionId, "Things keep moving."))))
                .andExpect(status().isAccepted());

        // After submission: guard reports true
        assertThat(guard.hasSubmissions(questionId)).isTrue();
        assertThat(guard.hasSubmissionsForExam(examId)).isTrue();

        // 1. Delete exam is 409
        mockMvc.perform(delete("/api/exams/" + examId)
                        .header("Authorization", "Bearer " + teacher.token()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        // 2. Delete question is 409
        mockMvc.perform(delete("/api/questions/" + questionId)
                        .header("Authorization", "Bearer " + teacher.token()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        // 3. Criteria create/update/delete are 409
        mockMvc.perform(post("/api/questions/" + questionId + "/criteria")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("description", "Extra", "maxMarks", 2.0))))
                .andExpect(status().isConflict());

        mockMvc.perform(put("/api/questions/" + questionId + "/criteria/" + criterionId)
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("description", "Modified", "maxMarks", 8.0))))
                .andExpect(status().isConflict());

        mockMvc.perform(delete("/api/questions/" + questionId + "/criteria/" + criterionId)
                        .header("Authorization", "Bearer " + teacher.token()))
                .andExpect(status().isConflict());

        // 4. Update question with changed text or marks is 409
        Map<String, Object> changedText = new LinkedHashMap<>(questionBody);
        changedText.put("text", "Changed question text");
        mockMvc.perform(put("/api/questions/" + questionId)
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(changedText)))
                .andExpect(status().isConflict());

        Map<String, Object> changedMarks = new LinkedHashMap<>(questionBody);
        changedMarks.put("maxMarks", 15.0);
        mockMvc.perform(put("/api/questions/" + questionId)
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(changedMarks)))
                .andExpect(status().isConflict());

        // 5. Update question with ONLY model answer or keywords changed still succeeds (200)
        Map<String, Object> changedAnswerKey = new LinkedHashMap<>(questionBody);
        changedAnswerKey.put("modelAnswer", "Refined model answer without changing text or marks.");
        changedAnswerKey.put("keywords", List.of("inertia", "momentum", "force"));
        mockMvc.perform(put("/api/questions/" + questionId)
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(changedAnswerKey)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modelAnswer").value("Refined model answer without changing text or marks."))
                .andExpect(jsonPath("$.keywords.length()").value(3));
    }
}
