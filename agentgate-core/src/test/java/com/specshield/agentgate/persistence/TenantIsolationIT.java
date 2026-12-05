package com.specshield.agentgate.persistence;

import static com.specshield.agentgate.application.DemoData.TENANT_BLUEWATER;
import static com.specshield.agentgate.application.DemoData.TENANT_CEDAR;
import static org.assertj.core.api.Assertions.assertThat;

import com.specshield.agentgate.application.ApprovalStore;
import com.specshield.agentgate.application.AuditLog;
import com.specshield.agentgate.application.Directory;
import com.specshield.agentgate.application.TicketStore;
import com.specshield.agentgate.domain.ApprovalDecision;
import com.specshield.agentgate.domain.Ticket;
import com.specshield.agentgate.domain.TicketNumber;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class TenantIsolationIT extends PersistenceTestSupport {

    @Autowired
    TicketStore tickets;

    @Autowired
    ApprovalStore approvals;

    @Autowired
    AuditLog audit;

    @Autowired
    Directory directory;

    @Test
    @DisplayName("AG-I00 tenant A queries never return tenant B rows (both tenants seeded)")
    void tenantQueriesNeverCrossTenants() {
        for (UUID[] pair : new UUID[][] {{TENANT_CEDAR, TENANT_BLUEWATER}, {TENANT_BLUEWATER, TENANT_CEDAR}}) {
            UUID tenant = pair[0];
            UUID other = pair[1];

            List<Ticket> own = tickets.list(tenant);
            List<Ticket> others = tickets.list(other);
            assertThat(own).hasSize(20).allSatisfy(t -> assertThat(t.tenantId()).isEqualTo(tenant));
            assertThat(others).isNotEmpty();

            for (Ticket foreign : others) {
                assertThat(tickets.find(tenant, foreign.id())).isEmpty();
                // Numbers overlap between tenants (both start at FS-1001): the same number finds the own ticket only.
                tickets.findByNumber(tenant, foreign.number())
                        .ifPresent(t -> assertThat(t.tenantId()).isEqualTo(tenant));
                assertThat(approvals.listForTicket(tenant, foreign.id())).isEmpty();
                assertThat(audit.forTicket(tenant, foreign.id())).isEmpty();
            }
            for (ApprovalDecision decision : ApprovalDecision.values()) {
                approvals
                        .list(other, decision)
                        .forEach(a -> assertThat(approvals.find(tenant, a.id())).isEmpty());
                assertThat(approvals.list(tenant, decision))
                        .allSatisfy(a -> assertThat(a.tenantId()).isEqualTo(tenant));
            }
            assertThat(audit.list(tenant))
                    .isNotEmpty()
                    .allSatisfy(e -> assertThat(e.tenantId()).isEqualTo(tenant));
            assertThat(directory.users(tenant))
                    .hasSize(3)
                    .allSatisfy(u -> assertThat(u.tenantId()).isEqualTo(tenant));
            assertThat(directory.technicians(tenant))
                    .hasSize(4)
                    .allSatisfy(t -> assertThat(t.tenantId()).isEqualTo(tenant));
            directory
                    .users(other)
                    .forEach(u -> assertThat(directory.user(tenant, u.id())).isEmpty());
            directory
                    .technicians(other)
                    .forEach(t ->
                            assertThat(directory.technician(tenant, t.id())).isEmpty());
            assertThat(directory.tenant(tenant)).isPresent();
        }
        assertThat(tickets.findByNumber(TENANT_CEDAR, new TicketNumber(1001))
                        .orElseThrow()
                        .tenantId())
                .isEqualTo(TENANT_CEDAR);
        assertThat(tickets.findByNumber(TENANT_BLUEWATER, new TicketNumber(1001))
                        .orElseThrow()
                        .tenantId())
                .isEqualTo(TENANT_BLUEWATER);
    }

    @Test
    @DisplayName("the database refuses a row that points at another tenant's user or technician")
    void compositeForeignKeysHoldTenantsApart() {
        Ticket cedar = tickets.list(TENANT_CEDAR).getFirst();
        UUID bluewaterTechnician =
                directory.technicians(TENANT_BLUEWATER).getFirst().id();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.sql(
                                "UPDATE tickets SET assigned_technician_id = :tech, status = 'ASSIGNED' WHERE id = :id")
                        .param("tech", bluewaterTechnician)
                        .param("id", cedar.id())
                        .update())
                .hasMessageContaining("violates foreign key constraint");
    }
}
