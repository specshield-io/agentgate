package com.specshield.agentgate.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ActorTypeTest {

    @Test
    @DisplayName("only humans may decide approvals; agents never may")
    void onlyHumansDecide() {
        assertThat(ActorType.HUMAN.mayDecideApprovals()).isTrue();
        assertThat(ActorType.AGENT.mayDecideApprovals()).isFalse();
    }
}
