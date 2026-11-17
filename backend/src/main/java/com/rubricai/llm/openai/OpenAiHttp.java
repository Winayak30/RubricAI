package com.rubricai.llm.openai;

import com.fasterxml.jackson.databind.JsonNode;
import com.rubricai.common.config.LlmProperties;
import com.rubricai.llm.PermanentLlmException;
import com.rubricai.llm.TransientLlmException;
import java.net.http.HttpClient;
import java.util.Objects;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * HTTP plumbing and error mapping shared by {@link OpenAiLlmClient} and {@link OpenAiEmbeddingClient}.
 *
 * <p><strong>Secrets.</strong> The API key travels only in the {@code Authorization} header. Exception
 * messages built here contain a status code or a short fixed phrase and nothing else: never the
 * provider's response body (providers can echo parts of the key or the prompt in error text), never
 * the request. For HTTP errors the original exception is dropped for the same reason.
 */
final class OpenAiHttp {

    private OpenAiHttp() {
    }

    /** Builder with base URL, auth header and timeouts. Tests bind a mock server to it before building. */
    static RestClient.Builder restClientBuilder(LlmProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                // HTTP/1.1 only: no h2c upgrade attempt over plain http, which some proxies mishandle.
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                // Never follow redirects: a redirect could carry the Authorization header to another host.
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());

        return RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + Objects.toString(properties.apiKey(), ""))
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE);
    }

    /**
     * POSTs {@code body} as JSON and returns the parsed response.
     *
     * <p>Mapping, as agreed for ST-2: timeouts, I/O errors, 429 and 5xx are transient (a retry may
     * work); 400, 401, 403 and 404 are permanent (the request or the configuration is wrong). Other
     * 4xx codes are permanent too, except 408 (request timeout), which is transient.
     */
    static JsonNode postJson(RestClient client, String path, Object body) {
        ResponseEntity<JsonNode> response;
        try {
            response = client.post()
                    .uri(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    // Redirects are not followed, so a 3xx means the base URL is wrong. Retrying cannot fix it.
                    .onStatus(HttpStatusCode::is3xxRedirection, (req, res) -> {
                        throw new PermanentLlmException("LLM provider returned HTTP " + res.getStatusCode().value()
                                + " (check LLM_BASE_URL)");
                    })
                    .toEntity(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw mapStatus(e.getStatusCode().value());
        } catch (ResourceAccessException e) {
            // Timeouts and connection failures. The IOException is the cause; its message has no key.
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            throw new TransientLlmException(
                    "LLM provider unreachable or timed out (" + cause.getClass().getSimpleName() + ")", cause);
        } catch (RestClientException e) {
            // A 2xx whose body is not JSON, or JSON that cannot be read.
            throw new TransientLlmException("LLM provider returned an unreadable response");
        }

        JsonNode json = response.getBody();
        if (json == null || json.isMissingNode() || json.isNull()) {
            throw new TransientLlmException("LLM provider returned an empty response");
        }
        return json;
    }

    private static RuntimeException mapStatus(int status) {
        boolean transientStatus = status == 408 || status == 429 || status >= 500;
        String message = "LLM provider returned HTTP " + status;
        return transientStatus ? new TransientLlmException(message) : new PermanentLlmException(message);
    }
}
