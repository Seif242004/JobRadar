package com.jobradar.identity.application;

import com.jobradar.identity.config.IdentityProperties;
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
 * secrets come from the same secret store as everything else. Plain secrets are hashed with BCrypt at
 * startup, so they are never compared as strings (constant-time) and never held twice.
 */
@Component
public class ServiceClientRegistry {

    private static final Logger log = LoggerFactory.getLogger(ServiceClientRegistry.class);

    private final Map<String, Client> clients = new LinkedHashMap<>();
    private final PasswordEncoder passwordEncoder;
    private final String dummyHash;

    public ServiceClientRegistry(IdentityProperties properties, PasswordEncoder passwordEncoder) {
        this.passwordEncoder = passwordEncoder;
        this.dummyHash = passwordEncoder.encode("no-such-client");
        for (IdentityProperties.ServiceClient client : properties.serviceClients()) {
            if (client.id() == null || client.id().isBlank()) {
                continue;
            }
            if (!client.hasCredential()) {
                log.info("service client {} has no secret configured; it cannot request tokens", client.id());
                continue;
            }
            String hash = client.secretHash() != null && !client.secretHash().isBlank()
                    ? client.secretHash()
                    : passwordEncoder.encode(client.secret());
            clients.put(client.id(), new Client(client.id(), hash, Set.copyOf(client.scopes())));
        }
        log.info("service clients enabled: {}", clients.keySet());
    }

    /** The client, if the id exists and the secret matches. Unknown ids cost one BCrypt check too. */
    public Optional<Client> authenticate(String clientId, String secret) {
        if (clientId == null || secret == null) {
            return Optional.empty();
        }
        Client client = clients.get(clientId);
        if (client == null) {
            passwordEncoder.matches(secret, dummyHash);
            return Optional.empty();
        }
        return passwordEncoder.matches(secret, client.secretHash()) ? Optional.of(client) : Optional.empty();
    }

    public List<String> clientIds() {
        return List.copyOf(clients.keySet());
    }

    /** A registered service client and the scopes it may request. */
    public record Client(String id, String secretHash, Set<String> scopes) {
        @Override
        public String toString() {
            return "Client[id=" + id + ", scopes=" + scopes + "]";
        }
    }
}
