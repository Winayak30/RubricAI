package com.rubricai.llm.openai;

import com.rubricai.common.config.LlmProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.client.RestClient;

/** The HTTP client shared by the real chat and embedding clients. Not created under the mock profile. */
@Configuration
@Profile("!mock")
class OpenAiClientConfig {

    @Bean
    @Qualifier("openAiRestClient")
    RestClient openAiRestClient(LlmProperties properties) {
        return OpenAiHttp.restClientBuilder(properties).build();
    }
}
