package com.rubricai.exam;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.fasterxml.jackson.databind.JsonNode;
import com.rubricai.auth.AbstractAuthTest;
import com.rubricai.llm.EmbeddingClient;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Shared setup for the ST-3 API tests: the {@code mock} profile (deterministic embeddings, no key, no
 * network), a controllable submission guard (a Mockito mock that answers "no submissions" until a test
 * says otherwise) and a spy on the embedding client (to count calls and to make it fail).
 *
 * <p>Every test registers fresh users with random emails and creates its own exams, so tests never need
 * to clean the shared database.
 */
@ActiveProfiles("mock")
public abstract class AbstractExamTest extends AbstractAuthTest {

    @MockitoBean
    protected QuestionSubmissionGuard guard;

    @MockitoSpyBean
    protected EmbeddingClient embeddingClient;

    @Autowired
    protected JdbcTemplate jdbc;

    /** A registered, logged-in user. */
    protected record Account(UUID id, String token) {
    }

    /** One API call, described once so the ownership, 401 and 403 tests can share the list. */
    protected record Endpoint(String name, HttpMethod method, String path, Object body, boolean teacherOnly) {
    }

    protected Account account(String role) throws Exception {
        String email = uniqueEmail();
        UUID id = UUID.fromString(json(register(email, PASSWORD, role)).get("id").asText());
        String token = json(login(email, PASSWORD)).get("accessToken").asText();
        return new Account(id, token);
    }

    protected ResultActions call(Account as, HttpMethod method, String path, Object body) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, path);
        if (as != null) {
            builder.header("Authorization", "Bearer " + as.token());
        }
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
        }
        return mockMvc.perform(builder);
    }

    protected ResultActions get(Account as, String path) throws Exception {
        return call(as, HttpMethod.GET, path, null);
    }

    protected String raw(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    // ---- request bodies -----------------------------------------------------------------------------------

    protected static Map<String, Object> examBody(String title) {
        return Map.of("title", title);
    }

    protected static Map<String, Object> questionBody(String text, String modelAnswer, List<String> keywords,
                                                      Object maxMarks) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("text", text);
        body.put("modelAnswer", modelAnswer);
        if (keywords != null) {
            body.put("keywords", keywords);
        }
        body.put("maxMarks", maxMarks);
        return body;
    }

    protected static Map<String, Object> validQuestion() {
        return questionBody("What is photosynthesis?", "Plants turn light, water and carbon dioxide into glucose.",
                List.of("chlorophyll", "glucose"), 10);
    }

    protected static Map<String, Object> criterionBody(String description, Object maxMarks) {
        return Map.of("description", description, "maxMarks", maxMarks);
    }

    // ---- fixtures -----------------------------------------------------------------------------------------

    protected UUID createExam(Account teacher, String title) throws Exception {
        return id(call(teacher, HttpMethod.POST, "/api/exams", examBody(title)).andReturn());
    }

    protected UUID createQuestion(Account teacher, UUID examId) throws Exception {
        return createQuestion(teacher, examId, validQuestion());
    }

    protected UUID createQuestion(Account teacher, UUID examId, Map<String, Object> body) throws Exception {
        return id(call(teacher, HttpMethod.POST, "/api/exams/" + examId + "/questions", body).andReturn());
    }

    protected UUID createCriterion(Account teacher, UUID questionId, String description, Object marks) throws Exception {
        return id(call(teacher, HttpMethod.POST, "/api/questions/" + questionId + "/criteria",
                criterionBody(description, marks)).andReturn());
    }

    private UUID id(MvcResult result) throws Exception {
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        if (!node.hasNonNull("id")) {
            throw new AssertionError("Fixture call failed: HTTP " + result.getResponse().getStatus() + " "
                    + result.getResponse().getContentAsString());
        }
        return UUID.fromString(node.get("id").asText());
    }

    /** Every endpoint of the exam / question / criterion API that takes an id, with a valid body. */
    protected static List<Endpoint> idEndpoints(UUID exam, UUID question, UUID criterion) {
        List<Endpoint> all = new ArrayList<>();
        all.add(new Endpoint("GET exam", HttpMethod.GET, "/api/exams/" + exam, null, false));
        all.add(new Endpoint("PUT exam", HttpMethod.PUT, "/api/exams/" + exam, examBody("Renamed"), true));
        all.add(new Endpoint("DELETE exam", HttpMethod.DELETE, "/api/exams/" + exam, null, true));
        all.add(new Endpoint("GET questions", HttpMethod.GET, "/api/exams/" + exam + "/questions", null, false));
        all.add(new Endpoint("POST question", HttpMethod.POST, "/api/exams/" + exam + "/questions",
                validQuestion(), true));
        all.add(new Endpoint("GET question", HttpMethod.GET, "/api/questions/" + question, null, false));
        all.add(new Endpoint("PUT question", HttpMethod.PUT, "/api/questions/" + question, validQuestion(), true));
        all.add(new Endpoint("DELETE question", HttpMethod.DELETE, "/api/questions/" + question, null, true));
        all.add(new Endpoint("GET criteria", HttpMethod.GET, "/api/questions/" + question + "/criteria", null, true));
        all.add(new Endpoint("POST criterion", HttpMethod.POST, "/api/questions/" + question + "/criteria",
                criterionBody("New", 1), true));
        all.add(new Endpoint("PUT criterion", HttpMethod.PUT,
                "/api/questions/" + question + "/criteria/" + criterion, criterionBody("Edited", 1), true));
        all.add(new Endpoint("DELETE criterion", HttpMethod.DELETE,
                "/api/questions/" + question + "/criteria/" + criterion, null, true));
        return all;
    }

    /** The two collection endpoints that take no id. */
    protected static List<Endpoint> collectionEndpoints() {
        return List.of(
                new Endpoint("GET exams", HttpMethod.GET, "/api/exams", null, false),
                new Endpoint("POST exam", HttpMethod.POST, "/api/exams", examBody("X"), true));
    }
}
