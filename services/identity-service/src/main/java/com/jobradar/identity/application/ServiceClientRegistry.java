package com.jobradar.identity.application;

import com.jobradar.identity.config.IdentityProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * The services allowed to use the client-credentials grant, from {@code jobradar.identity.service-clients}.
 * Configuration rather than a table: the set of services changes only with a deployment, and the
 * secrets come from the same secret store as everything else.
 *
 * <p>A plain secret is kept as a SHA-256 digest and compared in constant time. BCrypt is made slow to
 * protect short passwords that people choose; these are long random values, and hashing each of them
 * at startup and again for every service token cost a small host seconds of CPU time. A configured
 * {@code secretHash} is still checked with BCrypt.
 */
@Component
public class ServiceClientRegistry {

    private static final Logger log = LoggerFactory.getLogger(ServiceClientRegistry.class);

    private final Map<String, Client> clients = new LinkedHashMap<>();
    private final PasswordEncoder passwordEncoder;

    public ServiceClientRegistry(IdentityProperties properties, PasswordEncoder passwordEncoder) {
        this.passwordEncoder = passwordEncoder;
        for (IdentityProperties.ServiceClient client : properties.serviceClients()) {
            if (client.id() == null || client.id().isBlank()) {
                continue;
            }
            if (!client.hasCredential()) {
                log.info("service client {} has no secret configured; it cannot request tokens", client.id());
                continue;
            }
            boolean hashed = client.secretHash() != null && !client.secretHash().isBlank();
            clients.put(client.id(), new Client(client.id(), hashed ? client.secretHash() : null,
                    hashed ? null : digest(client.secret()), Set.copyOf(client.scopes())));
        }
        log.info("service clients enabled: {}", clients.keySet());
    }

    /** The client, if the id exists and the secret matches. */
    public Optional<Client> authenticate(String clientId, String secret) {
        if (clientId == null || secret == null) {
            return Optional.empty();
        }
        Client client = clients.get(clientId);
        if (client == null) {
            return Optional.empty();
        }
        boolean matches = client.secretHash() != null
                ? passwordEncoder.matches(secret, client.secretHash())
                : MessageDigest.isEqual(client.secretDigest(), digest(secret));
        return matches ? Optional.of(client) : Optional.empty();
    }

    private static byte[] digest(String secret) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every Java runtime has SHA-256", e);
        }
    }

    public List<String> clientIds() {
        return List.copyOf(clients.keySet());
    }

    /** A registered service client and the scopes it may request; it has either a BCrypt hash or a digest. */
    public record Client(String id, String secretHash, byte[] secretDigest, Set<String> scopes) {
        @Override
        public String toString() {
            return "Client[id=" + id + ", scopes=" + scopes + "]";
        }
    }
}
