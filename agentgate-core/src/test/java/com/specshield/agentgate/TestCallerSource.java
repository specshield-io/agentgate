package com.specshield.agentgate;

import com.specshield.agentgate.application.Caller;
import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.web.CallerSource;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * TEST ONLY (agentgate-core's test class path; never in an application). Stands in for the bearer-token caller source
 * of agentgate-app, so the REST API can be exercised here without an authorization server: the caller comes from
 * {@code X-Test-Tenant}, {@code X-Test-User} and, for an agent, {@code X-Test-Client}. The role still comes from the
 * directory, exactly as in production. Token handling itself is tested in agentgate-app.
 */
@Component
public class TestCallerSource implements CallerSource {

    public static final String TENANT = "X-Test-Tenant";
    public static final String USER = "X-Test-User";
    public static final String CLIENT = "X-Test-Client";

    @Override
    public Optional<Caller> current(HttpServletRequest request) {
        String tenant = request.getHeader(TENANT);
        String user = request.getHeader(USER);
        if (tenant == null || user == null) {
            return Optional.empty();
        }
        String client = request.getHeader(CLIENT);
        ActorType type = client == null ? ActorType.HUMAN : ActorType.AGENT;
        return Optional.of(new Caller(
                UUID.fromString(tenant),
                UUID.fromString(user),
                type,
                client,
                Set.of("tickets:read", "tickets:write", "tickets:assign")));
    }
}
