package com.rubricai.llm.openai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rubricai.common.config.LlmProperties;
import com.rubricai.llm.EvaluationContext;
import com.rubricai.llm.EvaluationContext.Criterion;
import com.rubricai.llm.LlmRequest;
import com.rubricai.llm.PermanentLlmException;
import com.rubricai.llm.TransientLlmException;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * The real clients against {@link MockRestServiceServer}: no network, no key. Every failure scenario
 * answers with a body that contains the API key and the answer text, to prove that neither can reach an
 * exception message.
 */
class OpenAiClientsTest {

    private static final String API_KEY = "sk-TEST-SECRET-KEY-1234567890";
    private static final String ANSWER = "STUDENT-ANSWER-TEXT-XYZ";
    private static final String BASE = "https://api.test/v1";
    private static final int DIMENSION = 4;

    private final ObjectMapper mapper = new ObjectMapper();

    private MockRestServiceServer server;
    private OpenAiLlmClient llm;
    private OpenAiEmbeddingClient embeddings;

    private static LlmProperties properties(String baseUrl) {
        return new LlmProperties("openai", baseUrl, API_KEY, "chat-model-x", "embed-model-x", DIMENSION,
                Duration.ofSeconds(5), Duration.ofSeconds(60));
    }

    @BeforeEach
    void setUp() {
        LlmProperties properties = properties(BASE + "/"); // trailing slash must be tolerated
        RestClient.Builder builder = OpenAiHttp.restClientBuilder(properties);
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient client = builder.build();
        llm = new OpenAiLlmClient(client, properties);
        embeddings = new OpenAiEmbeddingClient(client, properties);
    }

    private static LlmRequest chatRequest() {
        return new LlmRequest("You grade answers. Reply in JSON.", "Answer: " + ANSWER,
                new EvaluationContext("Q", List.of(new Criterion(UUID.randomUUID(), "c", BigDecimal.ONE)), ANSWER));
    }

    private String chatBody(String content) throws Exception {
        return mapper.writeValueAsString(mapper.createObjectNode()
                .set("choices", mapper.createArrayNode().add(mapper.createObjectNode()
                        .set("message", mapper.createObjectNode().put("role", "assistant").put("content", content)))));
    }

    private String embeddingBody(double... values) throws Exception {
        var vector = mapper.createArrayNode();
        for (double v : values) {
            vector.add(v);
        }
        return mapper.writeValueAsString(mapper.createObjectNode()
                .set("data", mapper.createArrayNode().add(mapper.createObjectNode().set("embedding", vector))));
    }

    /** A provider error page that echoes the secrets, the way real providers sometimes do. */
    private static String leakyErrorBody() {
        return "{\"error\":{\"message\":\"Incorrect API key provided: " + API_KEY + ". Input was: " + ANSWER + "\"}}";
    }

    private static void assertNoSecrets(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            assertThat(String.valueOf(t.getMessage())).doesNotContain(API_KEY).doesNotContain(ANSWER);
            assertThat(t.toString()).doesNotContain(API_KEY).doesNotContain(ANSWER);
        }
    }

    // ---- chat: success --------------------------------------------------------------------------------

    @Test
    void chatReturnsTheMessageContentUnparsed() throws Exception {
        String raw = "{\"criteria\":[],\"confidence\":0.9}";
        server.expect(requestTo(BASE + "/chat/completions"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andRespond(withSuccess(chatBody(raw), MediaType.APPLICATION_JSON));

        assertThat(llm.evaluate(chatRequest()).rawOutput()).isEqualTo(raw);
        server.verify();
    }

    @Test
    void chatReturnsNonJsonContentAsIs() throws Exception {
        // The client does not validate. Judging this text is LlmResponseValidator's job (ST-6).
        server.expect(requestTo(BASE + "/chat/completions"))
                .andRespond(withSuccess(chatBody("I am sorry, I cannot do that"), MediaType.APPLICATION_JSON));

        assertThat(llm.evaluate(chatRequest()).rawOutput()).isEqualTo("I am sorry, I cannot do that");
    }

    @Test
    void chatRequestCarriesModelTemperatureZeroJsonFormatAndBothPrompts() throws Exception {
        server.expect(requestTo(BASE + "/chat/completions"))
                .andExpect(header("Authorization", "Bearer " + API_KEY))
                .andExpect(header("Content-Type", org.hamcrest.Matchers.startsWith("application/json")))
                .andExpect(jsonPath("$.model").value("chat-model-x"))
                .andExpect(jsonPath("$.temperature").value(0))
                .andExpect(jsonPath("$.response_format.type").value("json_object"))
                .andExpect(jsonPath("$.messages.length()").value(2))
                .andExpect(jsonPath("$.messages[0].role").value("system"))
                .andExpect(jsonPath("$.messages[0].content").value("You grade answers. Reply in JSON."))
                .andExpect(jsonPath("$.messages[1].role").value("user"))
                .andExpect(jsonPath("$.messages[1].content").value("Answer: " + ANSWER))
                .andRespond(withSuccess(chatBody("{}"), MediaType.APPLICATION_JSON));

        llm.evaluate(chatRequest());
        server.verify();
    }

    @Test
    void chatDoesNotSendTheStructuredContext() throws Exception {
        // The context is for the mock only. It holds the answer once more, so sending it would double the leak surface.
        server.expect(requestTo(BASE + "/chat/completions"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("criteria"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("questionText"))))
                .andRespond(withSuccess(chatBody("{}"), MediaType.APPLICATION_JSON));

        llm.evaluate(chatRequest());
        server.verify();
    }

    @Test
    void chatWithoutUsableContentIsTransient() throws Exception {
        for (String body : List.of("{}", "{\"choices\":[]}", "{\"choices\":[{\"message\":{\"content\":null}}]}",
                "{\"choices\":[{\"message\":{\"content\":\"  \"}}]}", "{\"choices\":[{\"message\":{\"content\":{\"a\":1}}}]}")) {
            server.reset();
            server.expect(requestTo(BASE + "/chat/completions"))
                    .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
            assertThatThrownBy(() -> llm.evaluate(chatRequest())).as(body).isInstanceOf(TransientLlmException.class);
        }
    }

    // ---- embeddings: success --------------------------------------------------------------------------

    @Test
    void embeddingParsesTheVector() throws Exception {
        server.expect(requestTo(BASE + "/embeddings"))
                .andExpect(header("Authorization", "Bearer " + API_KEY))
                .andExpect(jsonPath("$.model").value("embed-model-x"))
                .andExpect(jsonPath("$.input").value("some text"))
                .andExpect(jsonPath("$.dimensions").value(DIMENSION))
                .andRespond(withSuccess(embeddingBody(0.1, 0.2, 0.3, -0.4), MediaType.APPLICATION_JSON));

        assertThat(embeddings.embed("some text")).containsExactly(0.1f, 0.2f, 0.3f, -0.4f);
        assertThat(embeddings.dimension()).isEqualTo(DIMENSION);
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 3, 5, 1536})
    void embeddingOfTheWrongLengthIsPermanent(int length) throws Exception {
        server.expect(requestTo(BASE + "/embeddings"))
                .andRespond(withSuccess(embeddingBody(new double[length]), MediaType.APPLICATION_JSON));

        // Length 0 is reported as "no embedding" (transient: an empty answer from the provider);
        // every other wrong length is a configuration mismatch that no retry can fix.
        if (length == 0) {
            assertThatThrownBy(() -> embeddings.embed("x")).isInstanceOf(TransientLlmException.class);
        } else {
            assertThatThrownBy(() -> embeddings.embed("x"))
                    .isInstanceOf(PermanentLlmException.class)
                    .hasMessageContaining(String.valueOf(length))
                    .hasMessageContaining(String.valueOf(DIMENSION));
        }
    }

    @Test
    void embeddingWithMissingOrMalformedDataIsTransient() {
        for (String body : List.of("{}", "{\"data\":[]}", "{\"data\":[{}]}", "{\"data\":[{\"embedding\":\"abc\"}]}",
                "{\"data\":[{\"embedding\":[0.1,\"x\",0.3,0.4]}]}")) {
            server.reset();
            server.expect(requestTo(BASE + "/embeddings")).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
            assertThatThrownBy(() -> embeddings.embed("x")).as(body).isInstanceOf(TransientLlmException.class);
        }
    }

    // ---- error mapping, both clients ------------------------------------------------------------------

    private void assertBothClientsFail(HttpStatus status, Class<? extends RuntimeException> expected) {
        for (var call : List.<Supplier<Object>>of(() -> llm.evaluate(chatRequest()), () -> embeddings.embed(ANSWER))) {
            server.reset();
            server.expect(requestTo(org.hamcrest.Matchers.startsWith(BASE)))
                    .andRespond(withStatus(status).contentType(MediaType.APPLICATION_JSON).body(leakyErrorBody()));

            Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(call::get);

            assertThat(thrown).as("HTTP %s", status.value()).isInstanceOf(expected);
            assertThat(thrown.getMessage()).contains(String.valueOf(status.value()));
            assertNoSecrets(thrown);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {429, 500, 502, 503, 504, 408})
    void rateLimitServerErrorsAndRequestTimeoutAreTransient(int status) {
        assertBothClientsFail(HttpStatus.valueOf(status), TransientLlmException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 404, 422})
    void clientErrorsAreFatal(int status) {
        assertBothClientsFail(HttpStatus.valueOf(status), PermanentLlmException.class);
    }

    @Test
    void redirectIsPermanentAndNotFollowed() {
        assertBothClientsFail(HttpStatus.FOUND, PermanentLlmException.class);
    }

    @Test
    void timeoutAndIoErrorsAreTransient() {
        for (IOException failure : List.of(new SocketTimeoutException("Read timed out"),
                new HttpTimeoutException("request timed out"),
                new IOException("Connection reset " + API_KEY))) {
            server.reset();
            server.expect(requestTo(BASE + "/chat/completions")).andRespond(request -> {
                throw failure;
            });
            Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> llm.evaluate(chatRequest()));
            assertThat(thrown).isInstanceOf(TransientLlmException.class);
            // The exception class is reported, not the IO message (which could hold anything).
            assertThat(thrown.getMessage()).doesNotContain(API_KEY);

            server.reset();
            server.expect(requestTo(BASE + "/embeddings")).andRespond(request -> {
                throw failure;
            });
            assertThatThrownBy(() -> embeddings.embed("x")).isInstanceOf(TransientLlmException.class);
        }
    }

    @Test
    void unreadableSuccessBodyIsTransientAndDoesNotLeak() {
        server.expect(requestTo(BASE + "/chat/completions"))
                .andRespond(withSuccess("<html>" + API_KEY + ANSWER + "</html>", MediaType.TEXT_HTML));
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> llm.evaluate(chatRequest()));
        assertThat(thrown).isInstanceOf(TransientLlmException.class);
        assertNoSecrets(thrown);

        server.reset();
        server.expect(requestTo(BASE + "/chat/completions"))
                .andRespond(withSuccess("{not json " + API_KEY, MediaType.APPLICATION_JSON));
        Throwable thrown2 = org.assertj.core.api.Assertions.catchThrowable(() -> llm.evaluate(chatRequest()));
        assertThat(thrown2).isInstanceOf(TransientLlmException.class);
        assertNoSecrets(thrown2);
    }

    @Test
    void emptySuccessBodyIsTransient() {
        server.expect(requestTo(BASE + "/chat/completions")).andRespond(withSuccess());
        assertThatThrownBy(() -> llm.evaluate(chatRequest())).isInstanceOf(TransientLlmException.class);
    }

    // ---- real HTTP stack on localhost: the timeout settings are actually applied ------------------------

    @Test
    void readTimeoutIsEnforcedByTheRealHttpClient() throws Exception {
        // A local server that accepts the request and then stays silent for longer than the read timeout.
        HttpServer slow = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        slow.createContext("/", exchange -> {
            try {
                Thread.sleep(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        });
        slow.start();
        try {
            LlmProperties fast = new LlmProperties("openai", "http://127.0.0.1:" + slow.getAddress().getPort() + "/v1",
                    API_KEY, "m", "e", DIMENSION, Duration.ofSeconds(2), Duration.ofMillis(300));
            OpenAiLlmClient client = new OpenAiLlmClient(OpenAiHttp.restClientBuilder(fast).build(), fast);

            long start = System.nanoTime();
            Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> client.evaluate(chatRequest()));
            long elapsedMs = (System.nanoTime() - start) / 1_000_000;

            assertThat(thrown).isInstanceOf(TransientLlmException.class);
            assertThat(elapsedMs).as("must give up near the 300 ms read timeout, not wait for the server").isLessThan(2500);
            assertNoSecrets(thrown);
        } finally {
            slow.stop(0);
        }
    }

    @Test
    void connectionRefusedIsTransient() throws Exception {
        int closedPort;
        try (var socket = new java.net.ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
            closedPort = socket.getLocalPort();
        } // closed again: nothing listens on this port
        LlmProperties refused = new LlmProperties("openai", "http://127.0.0.1:" + closedPort + "/v1", API_KEY,
                "m", "e", DIMENSION, Duration.ofSeconds(2), Duration.ofSeconds(2));
        OpenAiEmbeddingClient client = new OpenAiEmbeddingClient(OpenAiHttp.restClientBuilder(refused).build(), refused);

        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> client.embed("x"));
        assertThat(thrown).isInstanceOf(TransientLlmException.class);
        assertNoSecrets(thrown);
    }
}
