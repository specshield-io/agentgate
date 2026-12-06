package com.specshield.agentgate.auth.users;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Pins the persona ids to agentgate-core's seed (DemoData: name-based UUIDs; DemoIdentityContractTest there). */
class DemoPersonasTest {

    private static UUID id(String name) {
        return UUID.nameUUIDFromBytes(("agentgate-demo:" + name).getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("six personas, three roles per tenant, ids derived exactly as the core seed derives them")
    void idsMatchTheSeed() {
        assertThat(DemoPersonas.CEDAR).isEqualTo(id("tenant:cedar-ridge"));
        assertThat(DemoPersonas.BLUEWATER).isEqualTo(id("tenant:bluewater"));
        assertThat(DemoPersonas.ALL).hasSize(6);
        for (DemoPersonas.Persona p : DemoPersonas.ALL) {
            String role = p.role().toLowerCase(java.util.Locale.ROOT);
            assertThat(p.userId()).as(p.username()).isEqualTo(id("user:" + role + ":" + p.tenantId()));
            assertThat(p.username()).endsWith("." + role);
        }
        assertThat(DemoPersonas.byUsername("cedar.staff"))
                .map(DemoPersonas.Persona::userId)
                .contains(UUID.fromString("f968d35b-b77c-3bf3-b6f7-91cb718d8de3"));
        assertThat(DemoPersonas.byUsername("nobody")).isEmpty();
        // The playground's tenant and operator (agentgate-core DemoIdentityContractTest pins the same literals).
        assertThat(DemoPersonas.DEMO_PUBLIC)
                .isEqualTo(id("tenant:demo-public"))
                .isEqualTo(UUID.fromString("28f7ab9d-f3f8-34c1-bf85-9c079c80df82"));
        assertThat(DemoPersonas.DEMO_PUBLIC_OPERATOR)
                .isEqualTo(id("user:staff:" + DemoPersonas.DEMO_PUBLIC))
                .isEqualTo(UUID.fromString("219d4042-b699-3b0c-babb-9694b1c4c78b"));
    }
}
