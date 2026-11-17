package com.rubricai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** Proves the app boots against real PostgreSQL + Redis, Flyway V1 applied, and the error format works. */
@AutoConfigureMockMvc
class ApplicationSmokeTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void flywayV1AppliedSuccessfully() {
        Boolean success = jdbc.queryForObject(
                "select success from flyway_schema_history where version = '1'", Boolean.class);
        assertThat(success).isTrue();
    }

    @Test
    void vectorExtensionAndV1TablesExist() {
        Integer ext = jdbc.queryForObject("select count(*) from pg_extension where extname = 'vector'", Integer.class);
        assertThat(ext).isEqualTo(1);

        List<String> tables = jdbc.queryForList(
                "select table_name from information_schema.tables where table_schema = 'public'", String.class);
        assertThat(tables).contains("users", "exams", "questions", "rubric_criteria");
    }

    @Test
    void questionsTableSupportsKeywordArrayAndVectorColumns() {
        // Round-trips the two non-trivial column types so a broken mapping shows up here, not in ST-3.
        jdbc.update("insert into users (id, email, password_hash, role) values ('00000000-0000-0000-0000-000000000001', 'smoke@example.com', 'x', 'TEACHER')");
        jdbc.update("insert into exams (id, teacher_id, title) values ('00000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', 'Smoke')");
        jdbc.update("insert into questions (exam_id, text, model_answer, keywords, max_marks, model_embedding) "
                + "values ('00000000-0000-0000-0000-000000000002', 'q', 'a', array['one','two'], 10, "
                + "(select array_fill(0.5::real, array[1536])::vector))");

        Integer keywordCount = jdbc.queryForObject("select cardinality(keywords) from questions", Integer.class);
        Integer dimensions = jdbc.queryForObject("select vector_dims(model_embedding) from questions", Integer.class);
        assertThat(keywordCount).isEqualTo(2);
        assertThat(dimensions).isEqualTo(1536);

        jdbc.update("delete from questions");
        jdbc.update("delete from exams");
        jdbc.update("delete from users");
    }

    @Test
    void healthEndpointIsUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void unknownPathReturnsApiErrorShapeWithTraceId() throws Exception {
        mockMvc.perform(get("/api/does-not-exist").header("X-Trace-Id", "trace-abc-123"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("X-Trace-Id", "trace-abc-123"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.path").value("/api/does-not-exist"))
                .andExpect(jsonPath("$.traceId").value("trace-abc-123"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.fieldErrors").isArray());
    }

    @Test
    void unsafeTraceIdIsReplacedWithGeneratedOne() throws Exception {
        mockMvc.perform(get("/api/does-not-exist").header("X-Trace-Id", "bad id with spaces"))
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(jsonPath("$.traceId").value(org.hamcrest.Matchers.not("bad id with spaces")));
    }
}
