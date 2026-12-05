package com.specshield.agentgate.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The demo ids the authorization server puts into tokens ({@code auth-server}: DemoPersonas, tested there with the same
 * literals). The modules share no code, so both sides pin the values: a change on one side fails its build.
 */
class DemoIdentityContractTest {

    @Test
    @DisplayName("demo tenant and persona ids match the ones the authorization server issues")
    void idsArePinned() {
        assertThat(DemoData.TENANT_CEDAR).isEqualTo(UUID.fromString("1e029237-1173-301e-bf5a-f725ba86a08a"));
        assertThat(DemoData.TENANT_BLUEWATER).isEqualTo(UUID.fromString("06d202f0-6360-33a6-96cc-c951d3594cb2"));
        assertThat(DemoData.requester(DemoData.TENANT_CEDAR))
                .isEqualTo(UUID.fromString("7c71f7c7-faca-38be-849b-dcf0d68fcb10"));
        assertThat(DemoData.staff(DemoData.TENANT_CEDAR))
                .isEqualTo(UUID.fromString("f968d35b-b77c-3bf3-b6f7-91cb718d8de3"));
        assertThat(DemoData.supervisor(DemoData.TENANT_CEDAR))
                .isEqualTo(UUID.fromString("ab633521-e552-38ab-a75d-33ca75221b67"));
        assertThat(DemoData.requester(DemoData.TENANT_BLUEWATER))
                .isEqualTo(UUID.fromString("12773d97-6873-316f-9761-050d300680dc"));
        assertThat(DemoData.staff(DemoData.TENANT_BLUEWATER))
                .isEqualTo(UUID.fromString("763ccdae-bb46-394a-ab3c-3679477ffa74"));
        assertThat(DemoData.supervisor(DemoData.TENANT_BLUEWATER))
                .isEqualTo(UUID.fromString("ef33e0d7-82e1-3edb-b4a2-fa8342554cd9"));
    }
}
