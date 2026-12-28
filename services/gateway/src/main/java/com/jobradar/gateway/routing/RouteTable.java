package com.jobradar.gateway.routing;

import static com.jobradar.gateway.routing.ServiceRoute.exact;
import static com.jobradar.gateway.routing.ServiceRoute.prefix;

import java.util.List;
import java.util.Optional;

/**
 * The public API surface, exactly as the "Gateway routes" table of docs/v2/06-api-contracts.md. Order
 * matters: the first matching route wins, so exact routes come before the prefix that contains them
 * ({@code /api/agent/tools} before {@code /api/agent/**}).
 *
 * <p>{@code llm-gateway} has only the usage route; its other endpoints accept service tokens and are
 * never reachable from outside.
 */
public final class RouteTable {

    public static final List<ServiceRoute> ROUTES = List.of(
            prefix("identity-auth", Backend.IDENTITY, "/api/auth", "/auth").publicAccess(),
            prefix("identity-users", Backend.IDENTITY, "/api/users", "/users"),
            prefix("identity-admin", Backend.IDENTITY, "/api/admin", "/admin"),
            prefix("identity-invites", Backend.IDENTITY, "/api/invites", "/invites"),
            prefix("profile", Backend.PROFILE, "/api/profile", "/profiles"),
            prefix("ingestion-postings", Backend.INGESTION, "/api/postings", "/postings"),
            prefix("ingestion-sources", Backend.INGESTION, "/api/sources", "/sources"),
            prefix("matching-matches", Backend.MATCHING, "/api/matches", "/matches"),
            prefix("matching-search", Backend.MATCHING, "/api/search", "/search"),
            prefix("tailoring-cv", Backend.TAILORING, "/api/cv", "/cv-versions"),
            prefix("tailoring-ats", Backend.TAILORING, "/api/ats", "/ats"),
            exact("tailoring-cv-plan", Backend.TAILORING, "/api/cv-plan", "/cv-plan"),
            exact("tailoring-cv-line", Backend.TAILORING, "/api/cv-line", "/cv-line"),
            exact("tailoring-cv-render", Backend.TAILORING, "/api/cv-render", "/cv-render"),
            exact("tailoring-cold-email", Backend.TAILORING, "/api/cold-email", "/cold-email"),
            // Google's OAuth redirect carries no JWT; the service checks the state and PKCE verifier.
            exact("applications-gmail-callback", Backend.APPLICATION, "/api/applications/gmail/callback",
                    "/applications/gmail/callback").publicAccess(),
            prefix("applications", Backend.APPLICATION, "/api/applications", "/applications"),
            prefix("notifications", Backend.NOTIFICATION, "/api/notifications", "/notifications"),
            // Telegram's webhook carries no JWT; the service checks the secret-token header.
            exact("telegram-webhook", Backend.NOTIFICATION, "/api/channels/telegram/webhook",
                    "/channels/telegram/webhook").publicAccess(),
            prefix("notification-channels", Backend.NOTIFICATION, "/api/channels", "/channels"),
            exact("agent-tools", Backend.AGENT, "/api/agent/tools", "/tools"),
            prefix("agent-conversations", Backend.AGENT, "/api/agent", "/conversations"),
            exact("llm-usage", Backend.LLM_GATEWAY, "/api/llm/usage", "/v1/usage"));

    private RouteTable() {}

    /** The first route matching a public path, as the gateway resolves it. */
    public static Optional<ServiceRoute> resolve(String path) {
        return ROUTES.stream().filter(route -> route.rewrite(path).isPresent()).findFirst();
    }

    /** Ant patterns of every public (token-free) route, for the security configuration. */
    public static String[] publicPathPatterns() {
        return ROUTES.stream()
                .filter(route -> route.access() == ServiceRoute.Access.PUBLIC)
                .flatMap(route -> List.of(route.pathPatterns()).stream())
                .toArray(String[]::new);
    }
}
