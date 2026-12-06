package com.specshield.agentgate.auth.clients;

import com.specshield.agentgate.auth.config.AuthProperties;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;

/**
 * Where clients come from, in order: the two first-party clients (portal, playground), clients registered dynamically
 * (RFC 7591; kept in memory, the oldest evicted beyond the configured maximum), and client ids that are metadata
 * document URLs (fetched on demand, see {@link ClientMetadataDocuments}).
 *
 * <p>Known limitation (demo): dynamic registrations live in memory, so a restart forgets them and those MCP clients must
 * register again. Metadata-document clients are unaffected.
 */
public class AgentGateClientRepository implements RegisteredClientRepository {

    private final Map<String, RegisteredClient> firstParty;
    private final Map<String, RegisteredClient> dynamicById;
    private final Map<String, String> dynamicIdByClientId = new LinkedHashMap<>();
    private final ClientMetadataDocuments documents;

    public AgentGateClientRepository(
            ClientPolicy policy,
            String playgroundSecret,
            AuthProperties.DynamicClients dynamicClients,
            ClientMetadataDocuments documents) {
        this.firstParty = new ConcurrentHashMap<>(Map.of(
                ClientPolicy.PORTAL, policy.portal(), ClientPolicy.PLAYGROUND, policy.playground(playgroundSecret)));
        int max = dynamicClients.max();
        this.dynamicById = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, RegisteredClient> eldest) {
                if (size() > max) {
                    dynamicIdByClientId.remove(eldest.getValue().getClientId());
                    return true;
                }
                return false;
            }
        };
        this.documents = documents;
    }

    /**
     * Stores a dynamic registration, or an update of a first-party client by Spring Authorization Server itself (it
     * re-saves a client to upgrade the stored secret's hash, e.g. from {@code {noop}} to bcrypt).
     */
    @Override
    public synchronized void save(RegisteredClient client) {
        RegisteredClient existing = firstParty.get(client.getClientId());
        if (existing != null) {
            if (!existing.getId().equals(client.getId())) {
                throw new IllegalArgumentException("this client id cannot be registered");
            }
            firstParty.put(client.getClientId(), client);
            return;
        }
        if (ClientMetadataDocuments.isMetadataUrl(client.getClientId())) {
            throw new IllegalArgumentException("this client id cannot be registered");
        }
        dynamicById.put(client.getId(), client);
        dynamicIdByClientId.put(client.getClientId(), client.getId());
    }

    @Override
    public RegisteredClient findById(String id) {
        RegisteredClient client = firstParty.get(id);
        if (client != null) {
            return client;
        }
        synchronized (this) {
            client = dynamicById.get(id);
        }
        return client != null ? client : metadataDocument(id).orElse(null);
    }

    @Override
    public RegisteredClient findByClientId(String clientId) {
        RegisteredClient client = firstParty.get(clientId);
        if (client != null) {
            return client;
        }
        synchronized (this) {
            String id = dynamicIdByClientId.get(clientId);
            client = id == null ? null : dynamicById.get(id);
        }
        return client != null ? client : metadataDocument(clientId).orElse(null);
    }

    private Optional<RegisteredClient> metadataDocument(String clientId) {
        return documents == null ? Optional.empty() : documents.resolve(clientId);
    }
}
