package com.jobradar.gateway.routing;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One row of the routing table in docs/v2/06-api-contracts.md: a public path under {@code /api} and
 * the service path it maps to.
 *
 * <p>A <em>prefix</em> route maps the public prefix and everything below it
 * ({@code /api/cv/123/pdf} → {@code /cv-versions/123/pdf}); an <em>exact</em> route maps one path
 * only ({@code /api/llm/usage} → {@code /v1/usage}).
 *
 * @param id          route id, used in metrics and as the rate-limit bucket namespace
 * @param backend     where the request goes
 * @param publicPath  path the web app calls
 * @param servicePath path the service serves
 * @param exact       true to match {@code publicPath} only, false to match it and everything below
 * @param access      who may call it
 */
public record ServiceRoute(String id, Backend backend, String publicPath, String servicePath, boolean exact,
        Access access) {

    /** Who may call a route. */
    public enum Access {
        /** No token needed; rate limited per client IP. */
        PUBLIC,
        /** A valid access token is needed. */
        AUTHENTICATED
    }

    public static ServiceRoute prefix(String id, Backend backend, String publicPrefix, String servicePrefix) {
        return new ServiceRoute(id, backend, publicPrefix, servicePrefix, false, Access.AUTHENTICATED);
    }

    public static ServiceRoute exact(String id, Backend backend, String publicPath, String servicePath) {
        return new ServiceRoute(id, backend, publicPath, servicePath, true, Access.AUTHENTICATED);
    }

    public ServiceRoute publicAccess() {
        return new ServiceRoute(id, backend, publicPath, servicePath, exact, Access.PUBLIC);
    }

    /** Spring path patterns for the route predicate. */
    public String[] pathPatterns() {
        return exact ? new String[] {publicPath} : new String[] {publicPath, publicPath + "/**"};
    }

    /** Regex for Spring Cloud Gateway's {@code RewritePath}: keeps whatever follows the public prefix. */
    public String rewriteRegex() {
        return "^" + Pattern.quote(publicPath) + "(?<rest>/.*)?$";
    }

    /** Replacement for {@link #rewriteRegex()}; an absent {@code rest} group expands to nothing. */
    public String rewriteReplacement() {
        return servicePath + "${rest}";
    }

    /** The service path a public path maps to, or empty if this route does not match it. */
    public Optional<String> rewrite(String path) {
        if (exact) {
            return path.equals(publicPath) ? Optional.of(servicePath) : Optional.empty();
        }
        Matcher matcher = Pattern.compile(rewriteRegex()).matcher(path);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        String rest = matcher.group("rest");
        return Optional.of(servicePath + (rest == null ? "" : rest));
    }
}
