package com.jobradar.identity.config;

import com.jobradar.starter.JobRadarProperties;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.PathContainer;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * Ignores bearer tokens on identity's public endpoints ({@code jobradar.security.public-paths}).
 * Spring Security would otherwise validate any token sent there and answer 401 when it has expired,
 * which breaks {@code /auth/refresh} for exactly the client that needs it. The starter's resource
 * server picks this resolver up as a bean.
 */
@Configuration(proxyBeanMethods = false)
public class PublicEndpointTokenConfig {

    @Bean
    BearerTokenResolver bearerTokenResolver(JobRadarProperties properties) {
        List<PathPattern> publicPaths = properties.security().publicPaths().stream()
                .map(PathPatternParser.defaultInstance::parse)
                .toList();
        DefaultBearerTokenResolver resolver = new DefaultBearerTokenResolver();
        return request -> isPublic(request, publicPaths) ? null : resolver.resolve(request);
    }

    private static boolean isPublic(HttpServletRequest request, List<PathPattern> publicPaths) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        PathContainer container = PathContainer.parsePath(path);
        return publicPaths.stream().anyMatch(pattern -> pattern.matches(container));
    }
}
