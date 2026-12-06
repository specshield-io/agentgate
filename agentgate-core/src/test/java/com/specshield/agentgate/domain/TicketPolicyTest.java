package com.specshield.agentgate.domain;

import static com.specshield.agentgate.domain.Fixtures.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class TicketPolicyTest {

    @ParameterizedTest(name = "AG-U03 an AGENT with role {0} and every scope cannot decide approvals")
    @EnumSource(Role.class)
    void agentNeverDecides(Role role) {
        Approval approval =
                requested(started(assigned(newTicket(requesterA)))).approval().orElseThrow();
        Actor agent = Actor.agent(
                TENANT_A,
                SUPERVISOR_A,
                role,
                "any-client",
                Set.of("tickets:read", "tickets:write", "tickets:assign", "approvals:decide", "*"));
        assertThat(TicketPolicy.canDecideApproval(agent, approval)).isFalse();
    }

    @Test
    @DisplayName("AG-U03 only a HUMAN SUPERVISOR of the same tenant can decide approvals")
    void onlyHumanSupervisorDecides() {
        Approval approval =
                requested(started(assigned(newTicket(requesterA)))).approval().orElseThrow();
        assertThat(TicketPolicy.canDecideApproval(supervisorA, approval)).isTrue();
        assertThat(TicketPolicy.canDecideApproval(staffA, approval)).isFalse();
        assertThat(TicketPolicy.canDecideApproval(requesterA, approval)).isFalse();
        assertThat(TicketPolicy.canDecideApproval(supervisorB, approval)).isFalse();
    }

    @Test
    @DisplayName("AG-U04 a requester can view only their own tickets")
    void requesterSeesOwn() {
        Ticket own = newTicket(requesterA);
        Ticket someoneElses = newTicket(otherRequesterA);
        assertThat(TicketPolicy.canView(requesterA, own)).isTrue();
        assertThat(TicketPolicy.canView(requesterA, someoneElses)).isFalse();
        Actor requesterAgent = Actor.agent(TENANT_A, REQUESTER_A, Role.REQUESTER, "client", Set.of("tickets:read"));
        assertThat(TicketPolicy.canView(requesterAgent, someoneElses)).isFalse();
    }

    @Test
    @DisplayName("AG-U05 staff and supervisors view every ticket of their own tenant and none of another")
    void staffSeesOwnTenant() {
        Ticket ticketA = newTicket(requesterA);
        Ticket ticketB = newTicket(Actor.human(TENANT_B, STAFF_B, Role.REQUESTER));
        assertThat(TicketPolicy.canView(staffA, ticketA)).isTrue();
        assertThat(TicketPolicy.canView(supervisorA, ticketA)).isTrue();
        assertThat(TicketPolicy.canView(agentStaffA, ticketA)).isTrue();
        assertThat(TicketPolicy.canView(staffA, ticketB)).isFalse();
        assertThat(TicketPolicy.canView(supervisorA, ticketB)).isFalse();
        assertThat(TicketPolicy.canView(staffB, ticketA)).isFalse();
    }

    @Test
    @DisplayName("create, assign, start and request completion: own tenant, and working roles where it matters")
    void otherRules() {
        Ticket ticket = newTicket(requesterA);
        assertThat(TicketPolicy.canCreate(requesterA, TENANT_A)).isTrue();
        assertThat(TicketPolicy.canCreate(requesterA, TENANT_B)).isFalse();
        assertThat(TicketPolicy.canAssign(agentStaffA, ticket)).isTrue();
        assertThat(TicketPolicy.canAssign(requesterA, ticket)).isFalse();
        assertThat(TicketPolicy.canStart(supervisorA, ticket)).isTrue();
        assertThat(TicketPolicy.canStart(staffB, ticket)).isFalse();
        assertThat(TicketPolicy.canRequestCompletion(staffA, ticket)).isTrue();
        assertThat(TicketPolicy.canRequestCompletion(requesterA, ticket)).isFalse();
    }

    @Test
    @DisplayName("cancel: the human requester of the ticket or a human supervisor, never an agent")
    void cancelRules() {
        Ticket ticket = newTicket(requesterA);
        assertThat(TicketPolicy.canCancel(requesterA, ticket)).isTrue();
        assertThat(TicketPolicy.canCancel(supervisorA, ticket)).isTrue();
        assertThat(TicketPolicy.canCancel(otherRequesterA, ticket)).isFalse();
        assertThat(TicketPolicy.canCancel(staffA, ticket)).isFalse();
        assertThat(TicketPolicy.canCancel(supervisorB, ticket)).isFalse();
        assertThat(TicketPolicy.canCancel(
                        Actor.agent(TENANT_A, SUPERVISOR_A, Role.SUPERVISOR, "client", Set.of()), ticket))
                .isFalse();
    }

    @Test
    @DisplayName("supervisors read the agent kill switch; only a human supervisor changes it")
    void agentAccessPolicy() {
        org.assertj.core.api.Assertions.assertThat(TicketPolicy.canReadAgentAccess(Fixtures.supervisorA))
                .isTrue();
        org.assertj.core.api.Assertions.assertThat(TicketPolicy.canReadAgentAccess(Fixtures.staffA))
                .isFalse();
        org.assertj.core.api.Assertions.assertThat(TicketPolicy.canChangeAgentAccess(Fixtures.supervisorA))
                .isTrue();
        org.assertj.core.api.Assertions.assertThat(TicketPolicy.canChangeAgentAccess(Fixtures.staffA))
                .isFalse();
        Actor agentSupervisor = Actor.agent(
                Fixtures.TENANT_A, Fixtures.SUPERVISOR_A, Role.SUPERVISOR, "c", java.util.Set.of("tickets:write"));
        org.assertj.core.api.Assertions.assertThat(TicketPolicy.canChangeAgentAccess(agentSupervisor))
                .isFalse();
    }
}
