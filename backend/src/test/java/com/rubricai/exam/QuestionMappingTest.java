package com.rubricai.exam;

import static org.assertj.core.api.Assertions.assertThat;

import com.rubricai.AbstractIntegrationTest;
import com.rubricai.exam.exam.Exam;
import com.rubricai.exam.exam.ExamRepository;
import com.rubricai.exam.question.Question;
import com.rubricai.exam.question.QuestionRepository;
import com.rubricai.llm.mock.MockEmbeddingClient;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Proves the entity mapping of the two special columns against real PostgreSQL + pgvector: the
 * {@code vector(1536)} embedding (Hibernate's native vector type, no custom converter) and the
 * {@code text[]} keywords. Goes through the JPA entity both ways, and checks the stored value in SQL.
 */
@ActiveProfiles("mock")
class QuestionMappingTest extends AbstractIntegrationTest {

    @Autowired
    private QuestionRepository questions;

    @Autowired
    private ExamRepository exams;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID teacherId() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into users (id, email, password_hash, role) values (?, ?, 'x', 'TEACHER')", id,
                "mapping-" + id + "@example.com");
        return id;
    }

    @Test
    void embeddingRoundTripsThroughHibernateUnchanged() {
        Exam exam = exams.save(new Exam(teacherId(), "Mapping", Instant.now()));
        float[] vector = new MockEmbeddingClient(Question.EMBEDDING_DIMENSION).embed("round trip through pgvector");
        assertThat(vector).hasSize(1536);

        Question saved = questions.saveAndFlush(new Question(exam.getId(), "Q", "A", List.of(), new BigDecimal("5.0"),
                vector, 1, Instant.now()));

        // Stored as a real vector(1536) ...
        assertThat(jdbc.queryForObject("select vector_dims(model_embedding) from questions where id = ?",
                Integer.class, saved.getId())).isEqualTo(1536);
        // ... and read back, float for float.
        assertThat(load(saved.getId()).getModelEmbedding()).containsExactly(vector);
    }

    @Test
    void aNullEmbeddingRoundTripsAsNull() {
        Exam exam = exams.save(new Exam(teacherId(), "Null vector", Instant.now()));
        Question saved = questions.saveAndFlush(new Question(exam.getId(), "Q", "A", List.of(), new BigDecimal("1.0"),
                null, 1, Instant.now()));

        assertThat(jdbc.queryForObject("select model_embedding is null from questions where id = ?", Boolean.class,
                saved.getId())).isTrue();
        assertThat(load(saved.getId()).getModelEmbedding()).isNull();
    }

    @Test
    void embeddingCanBeReplacedAndCleared() {
        Exam exam = exams.save(new Exam(teacherId(), "Replace", Instant.now()));
        MockEmbeddingClient client = new MockEmbeddingClient(1536);
        Question saved = questions.saveAndFlush(new Question(exam.getId(), "Q", "A", List.of(), new BigDecimal("1.0"),
                client.embed("first"), 1, Instant.now()));

        float[] second = client.embed("second");
        saved.setModelEmbedding(second);
        questions.saveAndFlush(saved);
        assertThat(load(saved.getId()).getModelEmbedding()).containsExactly(second);

        saved.setModelEmbedding(null);
        questions.saveAndFlush(saved);
        assertThat(load(saved.getId()).getModelEmbedding()).isNull();
    }

    @Test
    void keywordsRoundTripAsATextArray() {
        Exam exam = exams.save(new Exam(teacherId(), "Keywords", Instant.now()));
        List<String> keywords = List.of("alpha", "two words", "with,comma", "with \"quote\"", "Ünïcode", "{brace}");
        Question saved = questions.saveAndFlush(new Question(exam.getId(), "Q", "A", keywords, new BigDecimal("1.0"),
                null, 1, Instant.now()));

        assertThat(jdbc.queryForObject("select cardinality(keywords) from questions where id = ?", Integer.class,
                saved.getId())).isEqualTo(6);
        assertThat(load(saved.getId()).getKeywords()).containsExactlyElementsOf(keywords);
    }

    @Test
    void emptyKeywordsStoreAsAnEmptyArrayNotNull() {
        Exam exam = exams.save(new Exam(teacherId(), "No keywords", Instant.now()));
        Question saved = questions.saveAndFlush(new Question(exam.getId(), "Q", "A", List.of(), new BigDecimal("1.0"),
                null, 1, Instant.now()));

        assertThat(jdbc.queryForObject("select cardinality(keywords) from questions where id = ?", Integer.class,
                saved.getId())).isZero();
        assertThat(load(saved.getId()).getKeywords()).isEmpty();
    }

    @Test
    void marksKeepOneDecimal() {
        Exam exam = exams.save(new Exam(teacherId(), "Marks", Instant.now()));
        Question saved = questions.saveAndFlush(new Question(exam.getId(), "Q", "A", List.of(), new BigDecimal("2.5"),
                null, 1, Instant.now()));
        assertThat(load(saved.getId()).getMaxMarks()).isEqualByComparingTo("2.5");
    }

    @Test
    void entityDimensionMatchesTheEmbeddingClientDimension() {
        // Question.EMBEDDING_DIMENSION, vector(N) in V1 and EMBEDDING_DIMENSION must all agree.
        assertThat(Question.EMBEDDING_DIMENSION).isEqualTo(1536);
        assertThat(new MockEmbeddingClient(Question.EMBEDDING_DIMENSION).dimension()).isEqualTo(1536);
    }

    @Test
    void toStringNeverContainsTheAnswerKeyOrTheVector() {
        Question q = new Question(UUID.randomUUID(), "secret question", "secret answer", List.of("secret keyword"),
                new BigDecimal("1.0"), new float[] {0.123f, 0.456f}, 1, Instant.now());
        assertThat(q.toString()).doesNotContain("secret").doesNotContain("0.123");
    }

    /** Each repository call runs in its own transaction (open-in-view is off), so this is a fresh read from the database. */
    private Question load(UUID id) {
        return questions.findById(id).orElseThrow();
    }
}
