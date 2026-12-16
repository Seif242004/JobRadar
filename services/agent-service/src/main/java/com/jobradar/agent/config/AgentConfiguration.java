package com.jobradar.agent.config;

import com.jobradar.agent.application.AgentSettings;
import com.jobradar.agent.application.agent.AgentLoop;
import com.jobradar.agent.application.port.ApplicationApi;
import com.jobradar.agent.application.port.IngestionApi;
import com.jobradar.agent.application.port.LlmClient;
import com.jobradar.agent.application.port.MatchingApi;
import com.jobradar.agent.application.port.ProfileApi;
import com.jobradar.agent.application.port.TailoringApi;
import com.jobradar.agent.application.prompt.PromptLibrary;
import com.jobradar.agent.application.prompt.SystemPrompts;
import com.jobradar.agent.application.prompt.TaskPrompter;
import com.jobradar.agent.application.tool.JsonSchemaValidator;
import com.jobradar.agent.application.tool.ToolExecutor;
import com.jobradar.agent.application.tool.ToolRegistry;
import com.jobradar.agent.application.tools.StandardTools;
import com.jobradar.agent.infra.http.HttpApplicationApi;
import com.jobradar.agent.infra.http.HttpIngestionApi;
import com.jobradar.agent.infra.http.HttpMatchingApi;
import com.jobradar.agent.infra.http.HttpProfileApi;
import com.jobradar.agent.infra.http.HttpTailoringApi;
import com.jobradar.agent.infra.llm.GatewayLlmClient;
import com.jobradar.starter.client.ServiceTokenProvider;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.concurrent.DelegatingSecurityContextExecutorService;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * Wires the agent: HTTP adapters for every service it calls, the gateway client, the tool set, the
 * executor and the loop. The application classes know nothing about Spring; this is the one place
 * where they meet it.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({AgentSettings.class, ServiceClientsProperties.class})
public class AgentConfiguration {

    /** Runs agent turns and their tool calls on virtual threads. */
    public static final String AGENT_EXECUTOR = "agentExecutor";

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * Virtual threads, carrying the submitting thread's security context: a turn started by a request
     * keeps the user's identity on its own thread and on every tool call it fans out, so user-facing
     * downstream calls carry the user's token.
     */
    @Bean(name = AGENT_EXECUTOR, destroyMethod = "shutdownNow")
    ExecutorService agentExecutor() {
        return new DelegatingSecurityContextExecutorService(Executors.newVirtualThreadPerTaskExecutor());
    }

    @Bean
    JsonSchemaValidator jsonSchemaValidator() {
        return new JsonSchemaValidator();
    }

    @Bean
    PromptLibrary promptLibrary() {
        return new PromptLibrary();
    }

    // --- downstream services ------------------------------------------------------------------------

    @Bean
    MatchingApi matchingApi(RestClient.Builder builder, ServiceClientsProperties clients, JsonMapper json) {
        return new HttpMatchingApi(client(builder, clients.matching(), clients, clients.readTimeout()), json);
    }

    @Bean
    IngestionApi ingestionApi(RestClient.Builder builder, ServiceClientsProperties clients, JsonMapper json) {
        return new HttpIngestionApi(client(builder, clients.ingestion(), clients, clients.readTimeout()), json);
    }

    @Bean
    TailoringApi tailoringApi(RestClient.Builder builder, ServiceClientsProperties clients, JsonMapper json) {
        // Tailoring renders a PDF before it answers.
        return new HttpTailoringApi(client(builder, clients.tailoring(), clients, clients.llmReadTimeout()), json);
    }

    @Bean
    ApplicationApi applicationApi(RestClient.Builder builder, ServiceClientsProperties clients, JsonMapper json) {
        return new HttpApplicationApi(client(builder, clients.application(), clients, clients.readTimeout()), json);
    }

    @Bean
    ProfileApi profileApi(RestClient.Builder builder, ServiceClientsProperties clients, JsonMapper json,
            ServiceTokenProvider serviceTokens) {
        RestClient user = client(builder, clients.profile(), clients, clients.readTimeout());
        RestClient internal = client(builder, clients.profile(), clients, clients.readTimeout()).mutate()
                .requestInterceptors(list -> list.clear())
                .requestInterceptor((request, body, execution) -> {
                    request.getHeaders().setBearerAuth(serviceTokens.token());
                    return execution.execute(request, body);
                })
                .build();
        return new HttpProfileApi(user, internal, json);
    }

    @Bean
    LlmClient llmClient(RestClient.Builder builder, ServiceClientsProperties clients, JsonMapper json,
            ServiceTokenProvider serviceTokens) {
        RestClient.Builder gateway = builder.clone().baseUrl(clients.llmGateway())
                .requestFactory(requestFactory(clients.connectTimeout(), clients.llmReadTimeout()));
        return new GatewayLlmClient(gateway, serviceTokens::token, json);
    }

    // --- the agent ----------------------------------------------------------------------------------

    @Bean
    TaskPrompter taskPrompter(LlmClient llm, PromptLibrary prompts, JsonSchemaValidator validator, JsonMapper json,
            AgentSettings settings) {
        return new TaskPrompter(llm, prompts, validator, json, settings.taskProfile());
    }

    @Bean
    ToolRegistry toolRegistry(MatchingApi matching, IngestionApi ingestion, ProfileApi profile, TailoringApi tailoring,
            ApplicationApi applications, TaskPrompter prompter) {
        return new ToolRegistry(StandardTools.create(matching, ingestion, profile, tailoring, applications, prompter));
    }

    @Bean
    ToolExecutor toolExecutor(ToolRegistry registry, JsonSchemaValidator validator,
            @Qualifier(AGENT_EXECUTOR) ExecutorService executor, AgentSettings settings) {
        return new ToolExecutor(registry, validator, executor, settings.toolTimeout());
    }

    @Bean
    AgentLoop agentLoop(LlmClient llm, ToolRegistry registry, ToolExecutor executor, AgentSettings settings,
            JsonMapper json) {
        return new AgentLoop(llm, registry, executor, settings, json);
    }

    @Bean
    SystemPrompts systemPrompts(PromptLibrary library, ProfileApi profile, Clock clock, AgentSettings settings) {
        return new SystemPrompts(library, profile, clock, settings.timezone());
    }

    private static RestClient client(RestClient.Builder builder, String baseUrl, ServiceClientsProperties clients,
            Duration readTimeout) {
        return builder.clone().baseUrl(baseUrl)
                .requestFactory(requestFactory(clients.connectTimeout(), readTimeout))
                .build();
    }

    private static JdkClientHttpRequestFactory requestFactory(Duration connectTimeout, Duration readTimeout) {
        // HTTP/1.1: inside the cluster there is no TLS, and h2c upgrade attempts only add a round trip.
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        return factory;
    }
}
