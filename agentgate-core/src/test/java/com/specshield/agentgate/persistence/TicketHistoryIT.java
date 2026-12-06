package com.specshield.agentgate.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.specshield.agentgate.application.DemoData;
import com.specshield.agentgate.application.NotFoundException;
import com.specshield.agentgate.application.StatusChange;
import com.specshield.agentgate.application.TicketService;
import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.domain.AuditAction;
import com.specshield.agentgate.domain.NewTicket;
import com.specshield.agentgate.domain.NotPermittedException;
import com.specshield.agentgate.domain.Priority;
import com.specshield.agentgate.domain.Role;
import com.specshield.agentgate.domain.Ticket;
import com.specshield.agentgate.domain.TicketStatus;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class TicketHistoryIT extends PersistenceTestSupport {

    static final UUID T = DemoData.TENANT_CEDAR;

    @Autowired
    TicketService tickets;

    private final Actor requester = Actor.human(T, DemoData.requester(T), Role.REQUESTER);
    private final Actor staff = Actor.human(T, DemoData.staff(T), Role.STAFF);
    private final Actor agent = Actor.agent(
            T, DemoData.staff(T), Role.STAFF, "test-agent", Set.of("tickets:read", "tickets:write", "tickets:assign"));

    @Test
    @DisplayName("status history lists each status step in order with actor type, without comments")
    void history() {
        Ticket created = tickets.create(
                requester, new NewTicket("Kitchen sink draining slowly", "Synthetic.", Priority.LOW, "1 Example Way"));
        UUID technician = tickets.technicians(staff).getFirst().id();
        tickets.comment(requester, created.id(), "Any update?");
        tickets.assign(agent, created.id(), technician);
        tickets.start(staff, created.id());

        List<StatusChange> history = tickets.history(requester, created.id());
        assertThat(history)
                .extracting(StatusChange::action, StatusChange::status, StatusChange::actorType)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                AuditAction.TICKET_CREATED, TicketStatus.NEW, ActorType.HUMAN),
                        org.assertj.core.groups.Tuple.tuple(
                                AuditAction.TICKET_ASSIGNED, TicketStatus.ASSIGNED, ActorType.AGENT),
                        org.assertj.core.groups.Tuple.tuple(
                                AuditAction.TICKET_STARTED, TicketStatus.IN_PROGRESS, ActorType.HUMAN));
    }

    @Test
    @DisplayName("history follows the view rule: another tenant gets not found")
    void historyNeedsView() {
        Ticket created = tickets.create(
                requester, new NewTicket("Kitchen sink draining slowly", null, Priority.LOW, "1 Example Way"));
        UUID other = DemoData.TENANT_BLUEWATER;
        Actor outsider = Actor.human(other, DemoData.supervisor(other), Role.SUPERVISOR);
        assertThatThrownBy(() -> tickets.history(outsider, created.id())).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("staff and agents acting for staff see their tenant's technicians; requesters do not")
    void technicians() {
        assertThat(tickets.technicians(agent))
                .hasSize(4)
                .allSatisfy(t -> assertThat(t.tenantId()).isEqualTo(T));
        UUID id = tickets.technicians(staff).getFirst().id();
        assertThat(tickets.technician(agent, id).id()).isEqualTo(id);
        assertThatThrownBy(() -> tickets.technicians(requester)).isInstanceOf(NotPermittedException.class);
        assertThatThrownBy(() -> tickets.technician(requester, id)).isInstanceOf(NotPermittedException.class);
        assertThatThrownBy(() -> tickets.technician(staff, UUID.randomUUID())).isInstanceOf(NotFoundException.class);
        UUID bluewaterTech = tickets.technicians(
                        Actor.human(DemoData.TENANT_BLUEWATER, DemoData.staff(DemoData.TENANT_BLUEWATER), Role.STAFF))
                .getFirst()
                .id();
        assertThatThrownBy(() -> tickets.technician(staff, bluewaterTech)).isInstanceOf(NotFoundException.class);
    }
}
