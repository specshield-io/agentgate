package com.specshield.agentgate.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.domain.InvalidInputException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PagingAndCallersTest {

    @Test
    @DisplayName("page sizes above 50 are clamped; invalid pages and sizes are refused")
    void pageQuery() {
        assertThat(new PageQuery(0, 500).size()).isEqualTo(50);
        assertThat(new PageQuery(3, 10).offset()).isEqualTo(30);
        assertThatThrownBy(() -> new PageQuery(-1, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PageQuery(0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("page results count pages and map items")
    void pageResult() {
        assertThat(new PageResult<>(List.of(), 0, 20, 0).totalPages()).isZero();
        assertThat(new PageResult<>(List.of(1), 0, 20, 41).totalPages()).isEqualTo(3);
        assertThat(new PageResult<>(List.of(1, 2), 1, 2, 4).map(i -> i * 10).items())
                .containsExactly(10, 20);
    }

    @Test
    @DisplayName("the text filter is optional, stripped and at most 200 characters")
    void ticketFilter() {
        assertThat(new TicketFilter(null, null, "  ").text()).isNull();
        assertThat(new TicketFilter(null, null, " leak ").text()).isEqualTo("leak");
        assertThat(TicketFilter.none().text()).isNull();
        assertThatThrownBy(() -> new TicketFilter(null, null, "x".repeat(201)))
                .isInstanceOf(InvalidInputException.class)
                .hasMessage("q must be at most 200 characters");
    }

    @Test
    @DisplayName("a caller key separates the person from each agent acting for them")
    void callerKey() {
        UUID tenant = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        Caller person = new Caller(tenant, user, ActorType.HUMAN, "agentgate-portal", null);
        Caller agent = new Caller(tenant, user, ActorType.AGENT, "claude-playground", null);
        Caller noClient = new Caller(tenant, user, ActorType.HUMAN, null, null);
        assertThat(person.key()).isNotEqualTo(agent.key());
        assertThat(noClient.key()).isEqualTo(user + "/-");
        assertThat(person.scopes()).isEmpty();
    }

    @Test
    @DisplayName("stored responses are defensive copies")
    void storedResponse() {
        byte[] body = {1, 2};
        StoredResponse response = new StoredResponse(201, body, "application/json", null);
        body[0] = 9;
        assertThat(response.body()).containsExactly(1, 2);
        assertThat(new StoredResponse(204, null, null, null).body()).isEmpty();
    }
}
