package com.specshield.agentgate.domain;

import static com.specshield.agentgate.domain.Fixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DomainValuesTest {

    @Test
    @DisplayName("ticket numbers print and parse as FS-n, 1 to 999999")
    void ticketNumbers() {
        assertThat(new TicketNumber(1042)).hasToString("FS-1042");
        assertThat(TicketNumber.parse("FS-1042")).isEqualTo(new TicketNumber(1042));
        assertThatIllegalArgumentException().isThrownBy(() -> new TicketNumber(0));
        assertThatIllegalArgumentException().isThrownBy(() -> new TicketNumber(1_000_000));
    }

    @ParameterizedTest(name = "\"{0}\" is not a ticket number")
    @ValueSource(strings = {"", "FS-", "fs-1", "FS-1234567", "FS-12a", "XX-12", " FS-1"})
    void badTicketNumbers(String text) {
        assertThatIllegalArgumentException().isThrownBy(() -> TicketNumber.parse(text));
    }

    @Test
    @DisplayName("null is not a ticket number")
    void nullTicketNumber() {
        assertThatIllegalArgumentException().isThrownBy(() -> TicketNumber.parse(null));
    }

    @Test
    @DisplayName("title 5..120, description up to 4,000, site address required; values are stripped, never echoed")
    void ticketFieldLimits() {
        assertThat(create("Fixit", "", "x").title()).isEqualTo("Fixit");
        assertThat(create("  Padded title  ", null, " 1 Example Way ").siteAddress())
                .isEqualTo("1 Example Way");
        assertThat(create("x".repeat(120), "d".repeat(4_000), "x").description())
                .hasSize(4_000);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> create("Four", "", "x"))
                .withMessage("title must be 5 to 120 characters");
        assertThatIllegalArgumentException().isThrownBy(() -> create("x".repeat(121), "", "x"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> create("Valid title", "d".repeat(4_001), "x"))
                .withMessage("description must be at most 4000 characters");
        assertThatIllegalArgumentException().isThrownBy(() -> create("Valid title", "", " "));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> create(null, "", "x"))
                .withMessage("title is required");
    }

    @Test
    @DisplayName("a description may contain at most 20 links; the message never echoes them")
    void descriptionLinkLimit() {
        String twenty = "see https://example.invalid/a ".repeat(19) + "www.example.invalid";
        assertThat(create("Valid title", twenty, "x").description()).contains("www.example.invalid");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> create("Valid title", twenty + " ftp://example.invalid/x", "x"))
                .withMessage("description must contain at most 20 links");
        // Words that merely look like links are not counted.
        assertThat(create("Valid title", "https:// alone, www alone, e.g. ".repeat(30), "x")
                        .description())
                .isNotBlank();
    }

    @Test
    @DisplayName("a ticket past NEW must have a technician, and versions are not negative")
    void ticketInvariants() {
        Ticket ticket = newTicket(requesterA);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Ticket(
                        ticket.id(),
                        ticket.tenantId(),
                        ticket.number(),
                        ticket.title(),
                        ticket.description(),
                        ticket.priority(),
                        ticket.siteAddress(),
                        ticket.requesterId(),
                        null,
                        TicketStatus.IN_PROGRESS,
                        0,
                        T0,
                        T0,
                        ticket.createdBy()));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Ticket(
                        ticket.id(),
                        ticket.tenantId(),
                        ticket.number(),
                        ticket.title(),
                        ticket.description(),
                        ticket.priority(),
                        ticket.siteAddress(),
                        ticket.requesterId(),
                        null,
                        TicketStatus.NEW,
                        -1,
                        T0,
                        T0,
                        ticket.createdBy()));
    }

    @Test
    @DisplayName("an agent always has a client id; humans have a role")
    void actors() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Actor.agent(TENANT_A, STAFF_A, Role.STAFF, " ", Set.of()))
                .withMessage("an agent must have a clientId");
        assertThatIllegalArgumentException().isThrownBy(() -> new ActorRef(ActorType.AGENT, STAFF_A, null));
        assertThat(new Actor(ActorType.HUMAN, TENANT_A, STAFF_A, Role.STAFF, null, null).scopes())
                .isEmpty();
        assertThat(staffA.isHuman()).isTrue();
        assertThat(agentStaffA.isHuman()).isFalse();
        assertThat(Role.REQUESTER.worksTickets()).isFalse();
    }

    @Test
    @DisplayName("approvals: decided ones have a HUMAN decider, rejected ones a reason, pending ones no decision")
    void approvalInvariants() {
        UUID id = UUID.randomUUID();
        ActorRef agent = agentStaffA.ref();
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new Approval(id, TENANT_A, id, agent, T0, "", ApprovalDecision.APPROVED, agent, T0, "", 0))
                .withMessage("only a human can decide an approval");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Approval(
                        id, TENANT_A, id, agent, T0, "", ApprovalDecision.REJECTED, supervisorA.ref(), T0, " ", 0))
                .withMessage("reason is required to reject");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Approval(
                        id, TENANT_A, id, agent, T0, "", ApprovalDecision.PENDING, supervisorA.ref(), null, "", 0));
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> new Approval(id, TENANT_A, id, agent, T0, "", ApprovalDecision.PENDING, null, T0, "", 0));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Approval(
                        id, TENANT_A, id, agent, T0, "n".repeat(1_001), ApprovalDecision.PENDING, null, null, "", 0));
    }

    @Test
    @DisplayName("tenants, users and technicians validate their names")
    void directoryRecords() {
        assertThat(new Tenant(TENANT_A, " Synthetic Co ").name()).isEqualTo("Synthetic Co");
        assertThat(new User(STAFF_A, TENANT_A, "Sam Staff", Role.STAFF).role()).isEqualTo(Role.STAFF);
        assertThat(technicianA.skills()).containsExactly("hvac");
        assertThatIllegalArgumentException().isThrownBy(() -> new Tenant(TENANT_A, ""));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Technician(UUID.randomUUID(), TENANT_A, "Tech", Set.of(), " "));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new AuditEvent(
                        TENANT_A, staffA.ref(), AuditAction.TICKET_STARTED, UUID.randomUUID(), null, null, "", T0));
    }

    private static Ticket create(String title, String description, String site) {
        return TicketWorkflow.create(
                        UUID.randomUUID(),
                        new TicketNumber(7),
                        new NewTicket(title, description, Priority.LOW, site),
                        requesterA,
                        T0,
                        CORRELATION)
                .ticket();
    }
}
