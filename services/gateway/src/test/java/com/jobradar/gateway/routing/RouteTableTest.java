package com.jobradar.gateway.routing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

class RouteTableTest {

    @Test
    void rewritesPrefixRoutesKeepingTheRest() {
        ServiceRoute cv = ServiceRoute.prefix("cv", Backend.TAILORING, "/api/cv", "/cv-versions");

        assertThat(cv.rewrite("/api/cv")).contains("/cv-versions");
        assertThat(cv.rewrite("/api/cv/")).contains("/cv-versions/");
        assertThat(cv.rewrite("/api/cv/1/pdf")).contains("/cv-versions/1/pdf");
        assertThat(cv.rewrite("/api/cvs")).isEmpty();
        assertThat(cv.rewrite("/api")).isEmpty();
    }

    @Test
    void rewritesExactRoutesOnlyForTheirPath() {
        ServiceRoute usage = ServiceRoute.exact("usage", Backend.LLM_GATEWAY, "/api/llm/usage", "/v1/usage");

        assertThat(usage.rewrite("/api/llm/usage")).contains("/v1/usage");
        assertThat(usage.rewrite("/api/llm/usage/x")).isEmpty();
        assertThat(usage.pathPatterns()).containsExactly("/api/llm/usage");
    }

    @Test
    void theRewriteRegexIsWhatSpringCloudGatewayApplies() {
        ServiceRoute agent = ServiceRoute.prefix("agent", Backend.AGENT, "/api/agent", "/conversations");

        assertThat("/api/agent/1/messages".replaceAll(agent.rewriteRegex(), agent.rewriteReplacement()))
                .isEqualTo("/conversations/1/messages");
        assertThat("/api/agent".replaceAll(agent.rewriteRegex(), agent.rewriteReplacement()))
                .isEqualTo("/conversations");
    }

    @Test
    void resolvesTheAgentToolsBeforeTheConversations() {
        assertThat(RouteTable.resolve("/api/agent/tools")).map(ServiceRoute::id).contains("agent-tools");
        assertThat(RouteTable.resolve("/api/agent/tools/x")).map(ServiceRoute::id).contains("agent-conversations");
        assertThat(RouteTable.resolve("/api/agent/42")).map(ServiceRoute::id).contains("agent-conversations");
    }

    @Test
    void onlyAuthAndTheTwoThirdPartyCallbacksArePublic() {
        assertThat(RouteTable.publicPathPatterns()).containsExactly("/api/auth", "/api/auth/**",
                "/api/applications/gmail/callback", "/api/channels/telegram/webhook");
    }

    @Test
    void resolvesTheThirdPartyCallbacksBeforeTheirPrefixes() {
        assertThat(RouteTable.resolve("/api/applications/gmail/callback")).map(ServiceRoute::id)
                .contains("applications-gmail-callback");
        assertThat(RouteTable.resolve("/api/applications/gmail")).map(ServiceRoute::id).contains("applications");
        assertThat(RouteTable.resolve("/api/channels/telegram/webhook")).map(ServiceRoute::id)
                .contains("telegram-webhook");
        assertThat(RouteTable.resolve("/api/channels/telegram/bind")).map(ServiceRoute::id)
                .contains("notification-channels");
    }

    @Test
    void routeIdsAreUniqueAndEveryRouteSitsUnderApi() {
        List<ServiceRoute> routes = RouteTable.ROUTES;

        assertThat(new HashSet<>(routes.stream().map(ServiceRoute::id).toList())).hasSize(routes.size());
        assertThat(routes).allSatisfy(route -> assertThat(route.publicPath()).startsWith("/api/"));
    }

    @Test
    void routesLlmGatewayOnlyForUsage() {
        assertThat(RouteTable.ROUTES)
                .filteredOn(route -> route.backend() == Backend.LLM_GATEWAY)
                .singleElement()
                .satisfies(route -> assertThat(route.servicePath()).isEqualTo("/v1/usage"));
    }
}
