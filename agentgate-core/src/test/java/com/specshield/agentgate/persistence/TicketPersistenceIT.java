package com.specshield.agentgate.persistence;

import static com.specshield.agentgate.application.DemoData.TENANT_BLUEWATER;
import static com.specshield.agentgate.application.DemoData.TENANT_CEDAR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.specshield.agentgate.application.ApprovalService;
import com.specshield.agentgate.application.ApprovalStore;
import com.specshield.agentgate.application.AuditLog;
import com.specshield.agentgate.application.DemoData;
import com.specshield.agentgate.application.Directory;
import com.specshield.agentgate.application.NotFoundException;
import com.specshield.agentgate.application.TicketService;
import com.specshield.agentgate.application.TicketStore;
import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.domain.Approval;
import com.specshield.agentgate.domain.ApprovalDecision;
import com.specshield.agentgate.domain.AuditAction;
import com.specshield.agentgate.domain.AuditEvent;
import com.specshield.agentgate.domain.NewTicket;
import com.specshield.agentgate.domain.NotPermittedException;
import com.specshield.agentgate.domain.Priority;
import com.specshield.agentgate.domain.Role;
import com.specshield.agentgate.domain.Ticket;
import com.specshield.agentgate.domain.TicketStatus;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

class TicketPersistenceIT extends PersistenceTestSupport {

    static final UUID T = TENANT_CEDAR;
    static final Actor requester = Actor.human(T, DemoData.requester(T), Role.REQUESTER);
    static final Actor staff = Actor.human(T, DemoData.staff(T), Role.STAFF);
    static final Actor supervisor = Actor.human(T, DemoData.supervisor(T), Role.SUPERVISOR);
    static final Actor agent =
            Actor.agent(T, DemoData.staff(T), Role.STAFF, "claude-playground", Set.of("tickets:write"));
    static final Actor agentSupervisor =
            Actor.agent(T, DemoData.supervisor(T), Role.SUPERVISOR, "claude-playground", Set.of("*"));

    @Autowired
    TicketService ticketService;

    @Autowired
    ApprovalService approvalService;

    @Autowired
    TicketStore tickets;

    @Autowired
    ApprovalStore approvals;

    @Autowired
    AuditLog audit;

    @Autowired
    Directory directory;

    @Test
    @DisplayName("the seed has 3 tenants, 9 users, 12 technicians and 53 tickets; the two companies in every status")
    void seedShape() {
        assertThat(count("tenants")).isEqualTo(3);
        assertThat(count("users")).isEqualTo(9);
        assertThat(count("technicians")).isEqualTo(12);
        assertThat(count("tickets")).isEqualTo(53);
        for (UUID tenant : List.of(TENANT_CEDAR, TENANT_BLUEWATER)) {
            Map<TicketStatus, Long> byStatus =
                    tickets.list(tenant).stream().collect(Collectors.groupingBy(Ticket::status, Collectors.counting()));
            assertThat(byStatus.keySet()).containsExactlyInAnyOrder(TicketStatus.values());
            assertThat(approvals.list(tenant, ApprovalDecision.PENDING)).hasSize(3);
            assertThat(approvals.list(tenant, ApprovalDecision.APPROVED))
                    .hasSize(3)
                    .allSatisfy(a -> assertThat(a.decidedBy().type()).isEqualTo(ActorType.HUMAN));
            assertThat(audit.list(tenant)).extracting(e -> e.actor().type()).contains(ActorType.HUMAN, ActorType.AGENT);
        }
        assertThat(demoData.seedIfEmpty()).as("seeding twice does nothing").isFalse();
        assertThat(count("tickets")).isEqualTo(53);
    }

    @Test
    @DisplayName("every closed seed ticket has an approval APPROVED by a human supervisor of its tenant")
    void seedClosedTicketsApproved() {
        for (UUID tenant : List.of(TENANT_CEDAR, TENANT_BLUEWATER)) {
            UUID supervisorId = DemoData.supervisor(tenant);
            tickets.list(tenant).stream()
                    .filter(t -> t.status() == TicketStatus.CLOSED)
                    .forEach(t -> assertThat(approvals.listForTicket(tenant, t.id()))
                            .anySatisfy(a -> {
                                assertThat(a.decision()).isEqualTo(ApprovalDecision.APPROVED);
                                assertThat(a.decidedBy().type()).isEqualTo(ActorType.HUMAN);
                                assertThat(a.decidedBy().userId()).isEqualTo(supervisorId);
                            }));
        }
    }

    @Test
    @DisplayName("a full workflow is stored with one audit row per mutation, with actor type and client id")
    void workflowPersistedAndAudited() {
        UUID technician = directory.technicians(T).getFirst().id();
        Ticket created = ticketService.create(
                agent, new NewTicket("Boiler pressure low", "Synthetic.", Priority.HIGH, "1 Example Way"));
        assertThat(created.number().value()).isEqualTo(1021);
        assertThat(created.requesterId()).isEqualTo(DemoData.staff(T));

        ticketService.assign(staff, created.id(), technician);
        ticketService.start(agent, created.id());
        Approval pending = ticketService.requestCompletion(agent, created.id(), "Pressure restored.");
        assertThat(ticketService.get(staff, created.id()).status()).isEqualTo(TicketStatus.COMPLETION_REQUESTED);
        Approval rejected = approvalService.reject(supervisor, pending.id(), "Need a photo of the gauge");
        assertThat(rejected.decision()).isEqualTo(ApprovalDecision.REJECTED);
        Approval again = ticketService.requestCompletion(staff, created.id(), "Photo attached.");
        Approval approved = approvalService.approve(supervisor, again.id());
        assertThat(approved.decidedBy()).isEqualTo(supervisor.ref());

        Ticket closed = ticketService.get(staff, created.number());
        assertThat(closed.status()).isEqualTo(TicketStatus.CLOSED);
        assertThat(closed.version()).isEqualTo(6);

        List<AuditEvent> events = audit.forTicket(T, created.id());
        assertThat(events)
                .extracting(AuditEvent::action)
                .containsExactly(
                        AuditAction.TICKET_CREATED,
                        AuditAction.TICKET_ASSIGNED,
                        AuditAction.TICKET_STARTED,
                        AuditAction.COMPLETION_REQUESTED,
                        AuditAction.COMPLETION_REJECTED,
                        AuditAction.COMPLETION_REQUESTED,
                        AuditAction.COMPLETION_APPROVED);
        assertThat(events)
                .extracting(e -> e.actor().type())
                .containsExactly(
                        ActorType.AGENT,
                        ActorType.HUMAN,
                        ActorType.AGENT,
                        ActorType.AGENT,
                        ActorType.HUMAN,
                        ActorType.HUMAN,
                        ActorType.HUMAN);
        assertThat(events.getFirst().actor().clientId()).isEqualTo("claude-playground");
        assertThat(events.get(1).actor().clientId()).isNull();
    }

    @Test
    @DisplayName("an agent cannot approve, even as a supervisor with every scope; nothing is written")
    void agentApprovalRefusedAndNothingWritten() {
        Approval pending = approvals.list(T, ApprovalDecision.PENDING).getFirst();
        long auditRows = count("audit_events");

        assertThatThrownBy(() -> approvalService.approve(agentSupervisor, pending.id()))
                .isInstanceOf(NotPermittedException.class);
        assertThatThrownBy(() -> approvalService.reject(agentSupervisor, pending.id(), "no"))
                .isInstanceOf(NotPermittedException.class);

        assertThat(approvals.find(T, pending.id()).orElseThrow().decision()).isEqualTo(ApprovalDecision.PENDING);
        assertThat(tickets.find(T, pending.ticketId()).orElseThrow().status())
                .isEqualTo(TicketStatus.COMPLETION_REQUESTED);
        assertThat(count("audit_events")).isEqualTo(auditRows);
    }

    @Test
    @DisplayName("the database refuses an approval decided by an agent, even when written directly")
    void databaseRefusesAgentDecision() {
        Approval pending = approvals.list(T, ApprovalDecision.PENDING).getFirst();
        assertThatThrownBy(() -> jdbc.sql("""
                                UPDATE approvals SET decision = 'APPROVED', decided_by_type = 'AGENT',
                                  decided_by_user_id = :user, decided_by_client_id = 'x', decided_at = now()
                                WHERE id = :id""")
                        .param("user", DemoData.supervisor(T))
                        .param("id", pending.id())
                        .update())
                .hasMessageContaining("approvals_decided_by_human");
    }

    @Test
    @DisplayName("audit events cannot be updated or deleted")
    void auditIsAppendOnly() {
        assertThatThrownBy(() -> jdbc.sql("UPDATE audit_events SET action = 'TICKET_CREATED'")
                        .update())
                .rootCause()
                .hasMessageContaining("audit_events is append-only: UPDATE is not allowed");
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM audit_events").update())
                .rootCause()
                .hasMessageContaining("audit_events is append-only: DELETE is not allowed");
    }

    @Test
    @DisplayName("saving a ticket read at an old version fails with an optimistic locking error")
    void staleVersionRejected() {
        Ticket stale = tickets.list(T).stream()
                .filter(t -> t.status() == TicketStatus.NEW)
                .findFirst()
                .orElseThrow();
        ticketService.assign(
                staff, stale.id(), directory.technicians(T).getFirst().id());

        assertThatThrownBy(() -> tickets.save(stale)).isInstanceOf(ObjectOptimisticLockingFailureException.class);
        Approval pending = approvals.list(T, ApprovalDecision.PENDING).getFirst();
        approvalService.reject(supervisor, pending.id(), "redo");
        assertThatThrownBy(() -> approvals.save(pending)).isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }

    @Test
    @DisplayName("requesters see only their own tickets; other tenants' and invisible tickets are not found")
    void visibilityThroughServices() {
        Actor otherTenantStaff = Actor.human(TENANT_BLUEWATER, DemoData.staff(TENANT_BLUEWATER), Role.STAFF);
        Ticket agentCreated = tickets.list(T).stream()
                .filter(t -> t.createdBy().type() == ActorType.AGENT)
                .findFirst()
                .orElseThrow();

        assertThat(ticketService.list(requester))
                .isNotEmpty()
                .allSatisfy(t -> assertThat(t.requesterId()).isEqualTo(requester.userId()));
        assertThat(ticketService.list(staff)).hasSize(20);
        assertThatThrownBy(() -> ticketService.get(requester, agentCreated.id()))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("ticket not found");
        assertThatThrownBy(() -> ticketService.get(otherTenantStaff, agentCreated.id()))
                .isInstanceOf(NotFoundException.class);
        // Numbers are per tenant: the same number from the other tenant is that tenant's own ticket.
        assertThat(ticketService.get(otherTenantStaff, agentCreated.number()).tenantId())
                .isEqualTo(TENANT_BLUEWATER);
        assertThatThrownBy(() -> ticketService.assign(staff, agentCreated.id(), UUID.randomUUID()))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("technician not found");
        assertThatThrownBy(() -> approvalService.approve(supervisor, UUID.randomUUID()))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("approval not found");
        assertThat(approvalService.pending(supervisor)).hasSize(3);
    }

    @Test
    @DisplayName("cancel is stored and audited; ticket numbers continue per tenant")
    void cancelAndNumbering() {
        Ticket created =
                ticketService.create(requester, new NewTicket("Porch light out", "", Priority.LOW, "2 Example Way"));
        Ticket cancelled = ticketService.cancel(requester, created.id(), "Fixed it myself");
        assertThat(cancelled.status()).isEqualTo(TicketStatus.CANCELLED);
        assertThat(audit.forTicket(T, created.id()))
                .extracting(AuditEvent::action)
                .containsExactly(AuditAction.TICKET_CREATED, AuditAction.TICKET_CANCELLED);

        Actor bluewater = Actor.human(TENANT_BLUEWATER, DemoData.requester(TENANT_BLUEWATER), Role.REQUESTER);
        Ticket other = ticketService.create(
                bluewater, new NewTicket("Gate latch broken", "", Priority.MEDIUM, "3 Example Way"));
        assertThat(created.number().value()).isEqualTo(1021);
        assertThat(other.number().value()).isEqualTo(1021);
    }

    private long count(String table) {
        Function<String, Long> q =
                t -> jdbc.sql("SELECT count(*) FROM " + t).query(Long.class).single();
        return q.apply(table);
    }
}
