package com.rubricai.submission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.rubricai.auth.AbstractAuthTest;
import com.rubricai.submission.dto.SubmissionRequest;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.ResultActions;

@ActiveProfiles({"test", "mock"})
class SubmissionApiTest extends AbstractAuthTest {

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private SubmissionRepository submissionRepository;

    private static final String STREAM = "eval.jobs";

    @BeforeEach
    void cleanStream() {
        redis.delete(STREAM);
    }

    private record Account(UUID id, String token) {
    }

    private Account account(String role) throws Exception {
        String email = uniqueEmail();
        UUID id = UUID.fromString(json(register(email, PASSWORD, role)).get("id").asText());
        String token = json(login(email, PASSWORD)).get("accessToken").asText();
        return new Account(id, token);
    }

    private UUID createExamWithCompleteQuestion(Account teacher) throws Exception {
        // Create exam
        String examRes = mockMvc.perform(post("/api/exams")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("title", "Biology 101"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID examId = UUID.fromString(objectMapper.readTree(examRes).get("id").asText());

        // Create question (10 marks)
        Map<String, Object> questionBody = new LinkedHashMap<>();
        questionBody.put("text", "Explain photosynthesis.");
        questionBody.put("modelAnswer", "Plants convert light energy into chemical energy.");
        questionBody.put("keywords", List.of("chloroplast", "glucose"));
        questionBody.put("maxMarks", 10.0);

        String questionRes = mockMvc.perform(post("/api/exams/" + examId + "/questions")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(questionBody)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID questionId = UUID.fromString(objectMapper.readTree(questionRes).get("id").asText());

        // Add rubric criterion (10 marks) to make rubric complete
        Map<String, Object> criterionBody = Map.of("description", "Complete definition", "maxMarks", 10.0);
        mockMvc.perform(post("/api/questions/" + questionId + "/criteria")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(criterionBody)))
                .andExpect(status().isCreated());

        return questionId;
    }

    private ResultActions postSubmission(Account student, String idempotencyKey, UUID questionId, String answerText)
            throws Exception {
        var req = post("/api/submissions");
        if (student != null) {
            req.header("Authorization", "Bearer " + student.token());
        }
        if (idempotencyKey != null) {
            req.header("Idempotency-Key", idempotencyKey);
        }
        if (questionId != null || answerText != null) {
            req.contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(new SubmissionRequest(questionId, answerText)));
        }
        return mockMvc.perform(req);
    }

    @Test
    void postSubmissionReturns202WithLocationAndBody() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID questionId = createExamWithCompleteQuestion(teacher);

        String key = "key-" + UUID.randomUUID();
        ResultActions result = postSubmission(student, key, questionId, "Plants use sunlight to make glucose.");

        result.andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.status").value("PENDING"));

        String body = result.andReturn().getResponse().getContentAsString();
        String submissionId = objectMapper.readTree(body).get("id").asText();

        result.andExpect(header().string("Location", "/api/submissions/" + submissionId));

        Long streamLen = redis.opsForStream().size(STREAM);
        assertThat(streamLen).isEqualTo(1L);
    }

    @Test
    void replayWithSameKeyReturnsSameIdAndStreamLengthStaysAtOne() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID questionId = createExamWithCompleteQuestion(teacher);

        String key = "key-" + UUID.randomUUID();
        String answer = "Identical student answer.";

        ResultActions first = postSubmission(student, key, questionId, answer)
                .andExpect(status().isAccepted());
        String id1 = json(first).get("id").asText();
        assertThat(redis.opsForStream().size(STREAM)).isEqualTo(1L);

        ResultActions replay = postSubmission(student, key, questionId, answer)
                .andExpect(status().isAccepted());
        String id2 = json(replay).get("id").asText();

        assertThat(id1).isEqualTo(id2);
        assertThat(redis.opsForStream().size(STREAM)).isEqualTo(1L);
    }

    @Test
    void concurrentSubmissionsWithSameKeyCreateOneRowAndOneStreamEntry() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID questionId = createExamWithCompleteQuestion(teacher);

        String key = "concurrent-key-" + UUID.randomUUID();
        String answer = "Concurrent answer payload.";

        int threadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        ConcurrentLinkedQueue<String> returnedIds = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<Integer> statusCodes = new ConcurrentLinkedQueue<>();

        List<Future<Void>> futures = new ArrayList<>();
        for (int i = 0; i < threadCount; i++) {
            futures.add(executor.submit(() -> {
                readyLatch.countDown();
                startLatch.await();
                var actions = postSubmission(student, key, questionId, answer);
                var mvcResult = actions.andReturn();
                statusCodes.add(mvcResult.getResponse().getStatus());
                JsonNode root = objectMapper.readTree(mvcResult.getResponse().getContentAsString());
                if (root.hasNonNull("id")) {
                    returnedIds.add(root.get("id").asText());
                }
                return null;
            }));
        }

        readyLatch.await();
        startLatch.countDown();

        for (Future<Void> f : futures) {
            f.get();
        }
        executor.shutdown();

        assertThat(statusCodes).hasSize(threadCount).allMatch(s -> s == 202);
        assertThat(returnedIds).hasSize(threadCount);
        String firstId = returnedIds.peek();
        assertThat(returnedIds).allMatch(id -> id.equals(firstId));

        long rowCount = submissionRepository.findByStudentIdAndIdempotencyKey(student.id(), key).stream().count();
        assertThat(rowCount).isEqualTo(1L);

        Long streamLen = redis.opsForStream().size(STREAM);
        assertThat(streamLen).isEqualTo(1L);
    }

    @Test
    void differentStudentsWithSameKeyAreIndependent() throws Exception {
        Account teacher = account("TEACHER");
        Account studentA = account("STUDENT");
        Account studentB = account("STUDENT");
        UUID questionId = createExamWithCompleteQuestion(teacher);

        String sharedKey = "shared-key-" + UUID.randomUUID();

        ResultActions resA = postSubmission(studentA, sharedKey, questionId, "Answer from student A")
                .andExpect(status().isAccepted());
        ResultActions resB = postSubmission(studentB, sharedKey, questionId, "Answer from student B")
                .andExpect(status().isAccepted());

        String idA = json(resA).get("id").asText();
        String idB = json(resB).get("id").asText();

        assertThat(idA).isNotEqualTo(idB);
        assertThat(redis.opsForStream().size(STREAM)).isEqualTo(2L);
    }

    @Test
    void sameKeyWithDifferentQuestionOrAnswerReturns409() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID question1 = createExamWithCompleteQuestion(teacher);
        UUID question2 = createExamWithCompleteQuestion(teacher);

        String key = "key-" + UUID.randomUUID();

        postSubmission(student, key, question1, "Original answer").andExpect(status().isAccepted());

        // Same key, different answer
        postSubmission(student, key, question1, "Different answer")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        // Same key, different question
        postSubmission(student, key, question2, "Original answer")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    void missingOrInvalidIdempotencyHeaderReturns400() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID questionId = createExamWithCompleteQuestion(teacher);

        // Missing header
        postSubmission(student, null, questionId, "Valid answer")
                .andExpect(status().isBadRequest());

        // Empty header
        postSubmission(student, "", questionId, "Valid answer")
                .andExpect(status().isBadRequest());

        // Non-printable character in header
        postSubmission(student, "key-with-\n-newline", questionId, "Valid answer")
                .andExpect(status().isBadRequest());

        // Oversized header (> 100 characters)
        String longKey = "k".repeat(101);
        postSubmission(student, longKey, questionId, "Valid answer")
                .andExpect(status().isBadRequest());
    }

    @Test
    void blankOrOversizedAnswerReturns400() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID questionId = createExamWithCompleteQuestion(teacher);

        String key = "key-" + UUID.randomUUID();

        // Blank answer
        postSubmission(student, key, questionId, "   ")
                .andExpect(status().isBadRequest());

        // Oversized answer (> 10,000 characters)
        String hugeAnswer = "a".repeat(10001);
        postSubmission(student, key + "-huge", questionId, hugeAnswer)
                .andExpect(status().isBadRequest());
    }

    @Test
    void incompleteRubricReturns422() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");

        // Create exam + question without criteria (rubric sum = 0 != 10)
        String examRes = mockMvc.perform(post("/api/exams")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("title", "Exam Incomplete"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID examId = UUID.fromString(objectMapper.readTree(examRes).get("id").asText());

        Map<String, Object> questionBody = new LinkedHashMap<>();
        questionBody.put("text", "Incomplete rubric question.");
        questionBody.put("modelAnswer", "Some model answer.");
        questionBody.put("keywords", List.of());
        questionBody.put("maxMarks", 10.0);

        String questionRes = mockMvc.perform(post("/api/exams/" + examId + "/questions")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(questionBody)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID questionId = UUID.fromString(objectMapper.readTree(questionRes).get("id").asText());

        postSubmission(student, "key-" + UUID.randomUUID(), questionId, "My answer")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.code").value("INCOMPLETE_RUBRIC"));
    }

    @Test
    void unknownQuestionReturns404() throws Exception {
        Account student = account("STUDENT");
        UUID randomQuestion = UUID.randomUUID();

        postSubmission(student, "key-" + UUID.randomUUID(), randomQuestion, "My answer")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void securityRolesAndAuthRestrictions() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID questionId = createExamWithCompleteQuestion(teacher);

        // Teacher cannot post submission -> 403
        postSubmission(teacher, "key-teacher", questionId, "Teacher answer")
                .andExpect(status().isForbidden());

        // Anonymous call -> 401
        postSubmission(null, "key-anon", questionId, "Anon answer")
                .andExpect(status().isUnauthorized());
    }

    @Test
    void studentCannotReadAnotherStudentsSubmission() throws Exception {
        Account teacher = account("TEACHER");
        Account studentA = account("STUDENT");
        Account studentB = account("STUDENT");
        UUID questionId = createExamWithCompleteQuestion(teacher);

        ResultActions createRes = postSubmission(studentA, "key-" + UUID.randomUUID(), questionId, "Student A answer")
                .andExpect(status().isAccepted());
        String submissionId = json(createRes).get("id").asText();

        // Student A reads own submission -> 200
        mockMvc.perform(get("/api/submissions/" + submissionId)
                        .header("Authorization", "Bearer " + studentA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(submissionId))
                .andExpect(jsonPath("$.questionId").value(questionId.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.idempotencyKey").doesNotExist())
                .andExpect(jsonPath("$.failureReason").doesNotExist())
                .andExpect(jsonPath("$.answerText").value("Student A answer"));

        // Student B reads student A submission -> 404 (does not leak existence)
        mockMvc.perform(get("/api/submissions/" + submissionId)
                        .header("Authorization", "Bearer " + studentB.token()))
                .andExpect(status().isNotFound());
    }

    @Test
    void getSubmissionsReturnsOnlyOwnPaginatedNewestFirst() throws Exception {
        Account teacher = account("TEACHER");
        Account studentA = account("STUDENT");
        Account studentB = account("STUDENT");
        UUID questionId = createExamWithCompleteQuestion(teacher);

        // Student A submits 3
        String idA1 = json(postSubmission(studentA, "k1", questionId, "Ans 1")).get("id").asText();
        String idA2 = json(postSubmission(studentA, "k2", questionId, "Ans 2")).get("id").asText();
        String idA3 = json(postSubmission(studentA, "k3", questionId, "Ans 3")).get("id").asText();

        // Student B submits 1
        postSubmission(studentB, "kB", questionId, "Ans B");

        // Student A lists submissions
        ResultActions listResult = mockMvc.perform(get("/api/submissions?page=0&size=10")
                        .header("Authorization", "Bearer " + studentA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content.length()").value(3));

        JsonNode content = json(listResult).get("content");
        assertThat(content.get(0).get("id").asText()).isEqualTo(idA3); // Newest first
        assertThat(content.get(1).get("id").asText()).isEqualTo(idA2);
        assertThat(content.get(2).get("id").asText()).isEqualTo(idA1);

        // Check internal fields are not exposed
        assertThat(content.get(0).has("idempotencyKey")).isFalse();
        assertThat(content.get(0).has("failureReason")).isFalse();
        assertThat(content.get(0).get("answerText").asText()).isEqualTo("Ans 3");
    }

    @Test
    void eleventhSubmissionWithinWindowReturns429WithRetryAfter() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID questionId = createExamWithCompleteQuestion(teacher);

        // 10 submissions allowed in 1-minute window
        for (int i = 1; i <= 10; i++) {
            postSubmission(student, "rate-key-" + i + "-" + UUID.randomUUID(), questionId, "Answer " + i)
                    .andExpect(status().isAccepted());
        }

        // 11th submission breaches rate limit -> 429
        postSubmission(student, "rate-key-11-" + UUID.randomUUID(), questionId, "Answer 11")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }
}
