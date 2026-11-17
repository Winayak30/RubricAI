package com.rubricai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.rubricai.exam.question.QuestionService;
import com.rubricai.llm.PermanentLlmException;
import com.rubricai.llm.TransientLlmException;
import com.rubricai.llm.mock.MockEmbeddingClient;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;

class EmbeddingTest extends AbstractExamTest {

    private static final String SECRET_QUESTION = "Secret-question-text-4417";
    private static final String SECRET_ANSWER = "Secret-model-answer-8820";

    private ListAppender<ILoggingEvent> logs;
    private Logger serviceLogger;

    @BeforeEach
    void captureLogs() {
        serviceLogger = (Logger) LoggerFactory.getLogger(QuestionService.class);
        logs = new ListAppender<>();
        logs.start();
        serviceLogger.addAppender(logs);
        // The spy is shared across tests in the cached context: start each test from a clean slate.
        Mockito.reset(embeddingClient);
    }

    @AfterEach
    void releaseLogs() {
        serviceLogger.detachAppender(logs);
        Mockito.reset(embeddingClient);
    }

    private String embeddingText(UUID question) {
        return jdbc.queryForObject("select model_embedding::text from questions where id = ?", String.class, question);
    }

    private Integer embeddingDims(UUID question) {
        return jdbc.queryForObject("select vector_dims(model_embedding) from questions where id = ?", Integer.class,
                question);
    }

    private boolean embeddingIsNull(UUID question) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select model_embedding is null from questions where id = ?",
                Boolean.class, question));
    }

    @Test
    void createComputesTheEmbeddingOfTheModelAnswer() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "Embed on create");

        UUID question = createQuestion(t, exam,
                questionBody("Q", "Plants make glucose from light.", List.of(), 5));

        verify(embeddingClient, times(1)).embed("Plants make glucose from light.");
        assertThat(embeddingDims(question)).isEqualTo(1536);
        // It is the vector the (deterministic) client produces for that text.
        float[] expected = new MockEmbeddingClient(1536).embed("Plants make glucose from light.");
        assertThat(parse(embeddingText(question))).containsExactly(expected);
    }

    @Test
    void embeddingRefreshesWhenTheModelAnswerChanges() throws Exception {
        Account t = account("TEACHER");
        UUID question = createQuestion(t, createExam(t, "Refresh"),
                questionBody("Q", "First model answer about cells.", List.of("cell"), 5));
        String before = embeddingText(question);
        Mockito.clearInvocations(embeddingClient);

        call(t, HttpMethod.PUT, "/api/questions/" + question,
                questionBody("Q", "A very different answer about volcanoes.", List.of("cell"), 5))
                .andExpect(status().isOk());

        verify(embeddingClient, times(1)).embed("A very different answer about volcanoes.");
        String after = embeddingText(question);
        assertThat(after).isNotEqualTo(before);
        assertThat(parse(after)).containsExactly(
                new MockEmbeddingClient(1536).embed("A very different answer about volcanoes."));
    }

    @Test
    void embeddingDoesNotRefreshWhenOnlyTheTitleOrOtherFieldsChange() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "Original title");
        UUID question = createQuestion(t, exam, questionBody("Q", "Stable answer text.", List.of("a"), 5));
        String before = embeddingText(question);
        Mockito.clearInvocations(embeddingClient);

        // Renaming the exam never touches the embedding.
        call(t, HttpMethod.PUT, "/api/exams/" + exam, examBody("New title")).andExpect(status().isOk());
        // Changing the question text, marks and keywords (same model answer) does not either.
        call(t, HttpMethod.PUT, "/api/questions/" + question,
                questionBody("Q reworded", "Stable answer text.", List.of("a", "b"), 8)).andExpect(status().isOk());

        verify(embeddingClient, never()).embed(anyString());
        assertThat(embeddingText(question)).isEqualTo(before);
    }

    @Test
    void failedEmbeddingOnCreateStillSavesTheQuestionWithANullEmbedding() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "Embedding down");
        doThrow(new TransientLlmException("Embedding provider unavailable")).when(embeddingClient).embed(anyString());

        UUID question = createQuestion(t, exam, questionBody(SECRET_QUESTION, SECRET_ANSWER, List.of("k"), 5));

        assertThat(jdbc.queryForObject("select count(*) from questions where id = ?", Integer.class, question))
                .isEqualTo(1);
        assertThat(embeddingIsNull(question)).isTrue();
        get(t, "/api/questions/" + question).andExpect(status().isOk());
    }

    @Test
    void permanentAndUnexpectedEmbeddingFailuresAreAlsoTolerated() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "Other failures");

        doThrow(new PermanentLlmException("Embedding request rejected")).when(embeddingClient).embed(anyString());
        UUID first = createQuestion(t, exam, questionBody("Q1", "A1", List.of(), 1));
        doThrow(new IllegalStateException("boom")).when(embeddingClient).embed(anyString());
        UUID second = createQuestion(t, exam, questionBody("Q2", "A2", List.of(), 1));

        assertThat(embeddingIsNull(first)).isTrue();
        assertThat(embeddingIsNull(second)).isTrue();
    }

    @Test
    void failedEmbeddingOnUpdateKeepsTheChangeAndNullsTheStaleVector() throws Exception {
        Account t = account("TEACHER");
        UUID question = createQuestion(t, createExam(t, "Update fails"),
                questionBody("Q", "Original answer.", List.of(), 5));
        assertThat(embeddingDims(question)).isEqualTo(1536);

        doThrow(new TransientLlmException("Embedding provider unavailable")).when(embeddingClient).embed(anyString());
        call(t, HttpMethod.PUT, "/api/questions/" + question, questionBody("Q", "New answer.", List.of(), 5))
                .andExpect(status().isOk());

        // The new answer is saved. The old vector described the old answer, so it must not be kept.
        assertThat(jdbc.queryForObject("select model_answer from questions where id = ?", String.class, question))
                .isEqualTo("New answer.");
        assertThat(embeddingIsNull(question)).isTrue();
    }

    @Test
    void failureWarningIsLoggedWithoutQuestionOrAnswerText() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "Log check");
        // The exception message deliberately contains the secrets: even then they must not be logged.
        doThrow(new TransientLlmException("provider echoed " + SECRET_ANSWER + " " + SECRET_QUESTION))
                .when(embeddingClient).embed(anyString());

        createQuestion(t, exam, questionBody(SECRET_QUESTION, SECRET_ANSWER, List.of("k"), 5));

        List<ILoggingEvent> warnings = logs.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
        assertThat(warnings).hasSize(1);
        for (ILoggingEvent event : logs.list) {
            String everything = event.getFormattedMessage() + " " + event.getThrowableProxy();
            assertThat(everything).doesNotContain(SECRET_QUESTION).doesNotContain(SECRET_ANSWER);
        }
        assertThat(warnings.get(0).getFormattedMessage()).contains("TransientLlmException");
    }

    @Test
    void embeddingIsNotRequestedForAnotherTeachersExam() throws Exception {
        Account owner = account("TEACHER");
        Account intruder = account("TEACHER");
        UUID exam = createExam(owner, "Not yours");
        Mockito.clearInvocations(embeddingClient);

        call(intruder, HttpMethod.POST, "/api/exams/" + exam + "/questions", validQuestion())
                .andExpect(status().isNotFound());

        verify(embeddingClient, never()).embed(anyString());
    }

    @Test
    void invalidRequestsDoNotCallTheEmbeddingProvider() throws Exception {
        Account t = account("TEACHER");
        UUID exam = createExam(t, "Cheap rejects");
        Mockito.clearInvocations(embeddingClient);

        call(t, HttpMethod.POST, "/api/exams/" + exam + "/questions", questionBody("Q", "A", List.of(), 0.3))
                .andExpect(status().isBadRequest());

        verify(embeddingClient, never()).embed(anyString());
    }

    /** "[0.1,0.2,...]" -> floats. pgvector prints float4 values, so parsing them gives back the exact floats. */
    private static float[] parse(String vector) {
        String[] parts = vector.substring(1, vector.length() - 1).split(",");
        float[] values = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            values[i] = Float.parseFloat(parts[i]);
        }
        return values;
    }
}
