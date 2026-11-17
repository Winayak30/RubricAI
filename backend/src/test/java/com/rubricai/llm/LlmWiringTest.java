package com.rubricai.llm;

import static org.assertj.core.api.Assertions.assertThat;

import com.rubricai.common.config.LlmProperties;
import com.rubricai.llm.mock.MockEmbeddingClient;
import com.rubricai.llm.mock.MockLlmClient;
import com.rubricai.llm.openai.LlmStartupCheckAccess;
import com.rubricai.llm.openai.OpenAiEmbeddingClient;
import com.rubricai.llm.openai.OpenAiLlmClient;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.validation.ValidationAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;

/**
 * Which LLM beans exist under which profile, plus the startup check and the embedding-dimension
 * default. Uses {@link ApplicationContextRunner}: no full application, no containers, no network.
 */
class LlmWiringTest {

    @EnableConfigurationProperties(LlmProperties.class)
    static class Props {
    }

    private static final String[] VALID = {
            "rubricai.llm.provider=openai",
            "rubricai.llm.base-url=https://api.openai.com/v1",
            "rubricai.llm.api-key=sk-TEST-SECRET-KEY-1234567890",
            "rubricai.llm.model=chat-model",
            "rubricai.llm.embedding-model=embed-model",
            "rubricai.llm.embedding-dimension=1536",
            "rubricai.llm.connect-timeout=5s",
            "rubricai.llm.read-timeout=60s"
    };

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class,
                        ValidationAutoConfiguration.class, JacksonAutoConfiguration.class))
                .withUserConfiguration(Props.class)
                // Scanning would pull in the whole application, so the LLM classes are listed explicitly.
                // @Profile on each class is still evaluated, which is exactly what is under test.
                .withUserConfiguration(MockLlmClient.class, MockEmbeddingClient.class)
                .withUserConfiguration(LlmStartupCheckAccess.allLlmOpenAiClasses())
                .withPropertyValues(VALID);
    }

    // ---- profile selection ---------------------------------------------------------------------------

    @Test
    void mockProfileLoadsOnlyTheMocks() {
        runner().withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("mock")).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx).hasSingleBean(LlmClient.class).hasSingleBean(EmbeddingClient.class);
            assertThat(ctx.getBean(LlmClient.class)).isInstanceOf(MockLlmClient.class);
            assertThat(ctx.getBean(EmbeddingClient.class)).isInstanceOf(MockEmbeddingClient.class);
            assertThat(ctx).doesNotHaveBean(OpenAiLlmClient.class).doesNotHaveBean(OpenAiEmbeddingClient.class);
        });
    }

    @Test
    void mockProfileNeedsNoApiKeyAndUsesTheConfiguredDimension() {
        runner().withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("mock"))
                .withPropertyValues("rubricai.llm.api-key=", "rubricai.llm.model=", "rubricai.llm.embedding-model=",
                        "rubricai.llm.embedding-dimension=128")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx.getBean(EmbeddingClient.class).dimension()).isEqualTo(128);
                    assertThat(ctx.getBean(EmbeddingClient.class).embed("hello world")).hasSize(128);
                });
    }

    @Test
    void mockBeansDoNotLoadWithoutTheMockProfile() {
        // No profile active (the default) and the profiles production and test would use.
        for (String[] profiles : new String[][] {{}, {"test"}, {"prod"}, {"test", "other"}}) {
            runner().withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles(profiles)).run(ctx -> {
                assertThat(ctx).hasNotFailed();
                assertThat(ctx).doesNotHaveBean(MockLlmClient.class).doesNotHaveBean(MockEmbeddingClient.class);
                assertThat(ctx.getBean(LlmClient.class)).isInstanceOf(OpenAiLlmClient.class);
                assertThat(ctx.getBean(EmbeddingClient.class)).isInstanceOf(OpenAiEmbeddingClient.class);
                assertThat(ctx.getBean(EmbeddingClient.class).dimension()).isEqualTo(1536);
            });
        }
    }

    // ---- startup check --------------------------------------------------------------------------------

    @Test
    void blankApiKeyFailsStartupOutsideMockAndTest() {
        for (String blank : new String[] {"", "   "}) {
            runner().withPropertyValues("rubricai.llm.api-key=" + blank).run(ctx -> {
                assertThat(ctx).hasFailed();
                assertThat(rootMessage(ctx.getStartupFailure())).contains("LLM_API_KEY");
            });
        }
    }

    @Test
    void missingApiKeyFailsStartup() {
        // withPropertyValues in `runner()` sets a key, so build the context without it.
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class,
                        ValidationAutoConfiguration.class, JacksonAutoConfiguration.class))
                .withUserConfiguration(Props.class)
                .withUserConfiguration(LlmStartupCheckAccess.allLlmOpenAiClasses())
                .withPropertyValues("rubricai.llm.base-url=https://x.test/v1", "rubricai.llm.embedding-dimension=4",
                        "rubricai.llm.provider=openai", "rubricai.llm.model=m", "rubricai.llm.embedding-model=e",
                        "rubricai.llm.connect-timeout=5s", "rubricai.llm.read-timeout=60s")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(rootMessage(ctx.getStartupFailure())).contains("LLM_API_KEY");
                });
    }

    @Test
    void blankModelNamesFailStartup() {
        runner().withPropertyValues("rubricai.llm.model=").run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(rootMessage(ctx.getStartupFailure())).contains("LLM_MODEL");
        });
        runner().withPropertyValues("rubricai.llm.embedding-model=").run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(rootMessage(ctx.getStartupFailure())).contains("EMBEDDING_MODEL");
        });
    }

    @Test
    void unsupportedProviderFailsStartup() {
        runner().withPropertyValues("rubricai.llm.provider=anthropic").run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(rootMessage(ctx.getStartupFailure())).contains("LLM_PROVIDER");
        });
    }

    @Test
    void validConfigurationStartsAndProviderIsCaseInsensitive() {
        runner().run(ctx -> assertThat(ctx).hasNotFailed());
        runner().withPropertyValues("rubricai.llm.provider=OpenAI").run(ctx -> assertThat(ctx).hasNotFailed());
    }

    @Test
    void startupCheckIsSkippedUnderTestAndMockProfiles() {
        for (String profile : new String[] {"test", "mock"}) {
            runner().withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles(profile))
                    .withPropertyValues("rubricai.llm.api-key=", "rubricai.llm.model=", "rubricai.llm.embedding-model=",
                            "rubricai.llm.provider=anything")
                    .run(ctx -> assertThat(ctx).as(profile).hasNotFailed());
        }
    }

    @Test
    void startupFailureMessageNeverContainsTheApiKey() {
        runner().withPropertyValues("rubricai.llm.model=", "rubricai.llm.provider=nope").run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(allMessages(ctx.getStartupFailure())).doesNotContain("sk-TEST-SECRET-KEY-1234567890");
        });
    }

    // ---- properties -----------------------------------------------------------------------------------

    @Test
    void invalidDimensionOrBlankBaseUrlFailsStartup() {
        runner().withPropertyValues("rubricai.llm.embedding-dimension=0").run(ctx -> assertThat(ctx).hasFailed());
        runner().withPropertyValues("rubricai.llm.base-url=").run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void baseUrlTrailingSlashesAreRemoved() {
        runner().withPropertyValues("rubricai.llm.base-url=https://example.test/v1//")
                .run(ctx -> assertThat(ctx.getBean(LlmProperties.class).baseUrl()).isEqualTo("https://example.test/v1"));
    }

    @Test
    void propertiesToStringHidesTheKey() {
        runner().run(ctx -> assertThat(ctx.getBean(LlmProperties.class).toString())
                .doesNotContain("sk-TEST-SECRET-KEY-1234567890").contains("<redacted>"));
    }

    @Test
    void defaultEmbeddingDimensionMatchesTheVectorColumnInTheMigration() throws IOException {
        // V1 declares vector(N). The default in application.yml must be the same N, or embeddings
        // would be rejected on insert. If a later migration changes the column, update both.
        String migration = new String(new ClassPathResource("db/migration/V1__users_exams_questions_rubric.sql")
                .getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        Matcher column = Pattern.compile("model_embedding\\s+vector\\((\\d+)\\)").matcher(migration);
        assertThat(column.find()).as("vector(N) column in V1").isTrue();
        int columnDimension = Integer.parseInt(column.group(1));

        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties properties = yaml.getObject();
        String declared = properties.getProperty("rubricai.llm.embedding-dimension");
        Matcher fallback = Pattern.compile("\\$\\{EMBEDDING_DIMENSION:(\\d+)}").matcher(String.valueOf(declared));
        assertThat(fallback.matches()).as("default of EMBEDDING_DIMENSION in application.yml: %s", declared).isTrue();

        assertThat(Integer.parseInt(fallback.group(1))).isEqualTo(columnDimension);
    }

    @Test
    void ymlDefaultsAreSane() throws IOException {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties p = yaml.getObject();
        assertThat(p.getProperty("rubricai.llm.base-url")).isEqualTo("${LLM_BASE_URL:https://api.openai.com/v1}");
        assertThat(p.getProperty("rubricai.llm.api-key")).isEqualTo("${LLM_API_KEY:}");
        assertThat(p.getProperty("rubricai.llm.provider")).isEqualTo("${LLM_PROVIDER:openai}");
    }

    // ---- helpers --------------------------------------------------------------------------------------

    private static String rootMessage(Throwable t) {
        Throwable root = t;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return String.valueOf(root.getMessage());
    }

    private static String allMessages(Throwable t) {
        StringBuilder all = new StringBuilder();
        for (Throwable e = t; e != null; e = e.getCause()) {
            all.append(e).append('\n');
        }
        return all.toString();
    }
}
