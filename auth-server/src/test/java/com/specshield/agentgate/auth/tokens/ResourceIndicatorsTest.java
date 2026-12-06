package com.specshield.agentgate.auth.tokens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.specshield.agentgate.auth.clients.ClientPolicy;
import com.specshield.agentgate.auth.config.AuthProperties;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

public class ResourceIndicatorsTest {

    public static final AuthProperties PROPERTIES = new AuthProperties(
            new AuthProperties.Resources("https://a.test/mcp", "https://a.test/api"),
            "pw",
            "{noop}s",
            List.of("https://a.test/callback"),
            null,
            null,
            null,
            null,
            null);

    private final ClientPolicy policy = new ClientPolicy(PROPERTIES);

    @Test
    @DisplayName("exactly one allowed resource is accepted; absent, several, or not allowed is invalid_target")
    void resource() {
        var portal = policy.portal();
        assertThat(ResourceIndicators.required(Map.of("resource", "https://a.test/api"), portal))
                .isEqualTo("https://a.test/api");
        assertThat(ResourceIndicators.required(Map.of("resource", new String[] {"https://a.test/api"}), portal))
                .isEqualTo("https://a.test/api");
        assertThatThrownBy(() -> ResourceIndicators.required(Map.of(), portal))
                .isInstanceOf(ResourceIndicators.InvalidTargetException.class);
        assertThatThrownBy(() -> ResourceIndicators.required(Map.of("resource", " "), portal))
                .isInstanceOf(ResourceIndicators.InvalidTargetException.class);
        assertThatThrownBy(() -> ResourceIndicators.required(Map.of("resource", "https://a.test/mcp"), portal))
                .isInstanceOf(ResourceIndicators.InvalidTargetException.class);
        assertThatThrownBy(() -> ResourceIndicators.required(
                        Map.of("resource", new String[] {"https://a.test/api", "https://a.test/mcp"}), portal))
                .isInstanceOf(ResourceIndicators.InvalidTargetException.class);
        assertThat(ResourceIndicators.single(null)).isNull();
        assertThat(ResourceIndicators.error("x").getErrorCode()).isEqualTo("invalid_target");
    }

    @Test
    @DisplayName("the playground may only target /mcp; the portal only /api; MCP clients only /mcp")
    void allowedResources() {
        assertThat(ClientPolicy.allowedResources(policy.playground("{noop}s"))).containsExactly("https://a.test/mcp");
        assertThat(ClientPolicy.allowedResources(policy.portal())).containsExactly("https://a.test/api");
    }
}
