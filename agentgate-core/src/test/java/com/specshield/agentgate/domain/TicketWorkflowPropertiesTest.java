package com.specshield.agentgate.domain;

import static com.specshield.agentgate.domain.Fixtures.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Label;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;
import net.jqwik.api.constraints.Size;
import net.jqwik.api.statistics.Statistics;

class TicketWorkflowPropertiesTest {

    /** One random step: which command, issued by which actor. */
    record Step(TicketCommand command, Actor actor) {}

    /** The decision that closed a ticket, with the role the decider had at the time. */
    record Closure(Approval approval, Actor decider) {}

    @Property(tries = 500)
    @Label(
            "AG-P01 random commands by random actors never close a ticket without an APPROVED decision by a HUMAN SUPERVISOR")
    void neverClosedWithoutHumanSupervisorApproval(@ForAll("steps") @Size(min = 20, max = 80) List<Step> steps) {
        Ticket ticket = newTicket(requesterA);
        Approval latest = null;
        List<Closure> closures = new ArrayList<>();

        for (Step step : steps) {
            Optional<TicketChange> change = apply(ticket, latest, step);
            if (change.isEmpty()) {
                continue;
            }
            Ticket before = ticket;
            ticket = change.get().ticket();
            latest = change.get().approval().orElse(latest);
            if (ticket.status() == TicketStatus.CLOSED && before.status() != TicketStatus.CLOSED) {
                closures.add(new Closure(change.get().approval().orElseThrow(), step.actor()));
            }
            assertThat(change.get().audit().actor()).isEqualTo(step.actor().ref());
        }

        Ticket last = ticket;
        // Guard against a vacuous pass: some sequences must reach CLOSED, and some must have an agent try to decide.
        Statistics.label("final status").collect(last.status());
        Statistics.label("agent tried to decide")
                .collect(steps.stream()
                        .anyMatch(s -> s.actor().type() == ActorType.AGENT
                                && (s.command() == TicketCommand.APPROVE_COMPLETION
                                        || s.command() == TicketCommand.REJECT_COMPLETION)));
        Statistics.label("final status")
                .coverage(c -> c.check(TicketStatus.CLOSED).percentage(p -> p >= 5));
        Statistics.label("agent tried to decide").coverage(c -> c.check(true).percentage(p -> p > 50));
        if (last.status() == TicketStatus.CLOSED) {
            assertThat(closures).singleElement().satisfies(closure -> {
                assertThat(closure.approval().decision()).isEqualTo(ApprovalDecision.APPROVED);
                assertThat(closure.approval().ticketId()).isEqualTo(last.id());
                assertThat(closure.approval().decidedBy().type()).isEqualTo(ActorType.HUMAN);
                assertThat(closure.decider().role()).isEqualTo(Role.SUPERVISOR);
                assertThat(closure.decider().tenantId()).isEqualTo(last.tenantId());
            });
        } else {
            assertThat(closures).isEmpty();
        }
    }

    /** Applies the step; a refused command (policy, state machine or validation) leaves the ticket unchanged. */
    private static Optional<TicketChange> apply(Ticket ticket, Approval latest, Step step) {
        Actor actor = step.actor();
        try {
            return Optional.of(
                    switch (step.command()) {
                        case ASSIGN -> TicketWorkflow.assign(ticket, technicianA, actor, T0, CORRELATION);
                        case START -> TicketWorkflow.start(ticket, actor, T0, CORRELATION);
                        case REQUEST_COMPLETION ->
                            TicketWorkflow.requestCompletion(ticket, UUID.randomUUID(), "note", actor, T0, CORRELATION);
                        case APPROVE_COMPLETION -> {
                            if (latest == null) {
                                yield null;
                            }
                            yield TicketWorkflow.approveCompletion(ticket, latest, actor, T0, CORRELATION);
                        }
                        case REJECT_COMPLETION -> {
                            if (latest == null) {
                                yield null;
                            }
                            yield TicketWorkflow.rejectCompletion(ticket, latest, "reason", actor, T0, CORRELATION);
                        }
                        case CANCEL -> TicketWorkflow.cancel(ticket, "reason", actor, T0, CORRELATION);
                    });
        } catch (NotPermittedException
                | IllegalTransitionException
                | IllegalArgumentException
                | IllegalStateException
                | NullPointerException refused) {
            return Optional.empty();
        }
    }

    /**
     * Plausible actors of tenant A (people and agents in every role) are weighted up so that many sequences get far
     * enough to close; adversarial ones (agents with SUPERVISOR role and every scope, other tenants, random
     * combinations) stay frequent enough that each sequence meets several of them.
     */
    @Provide
    Arbitrary<List<Step>> steps() {
        Set<String> allScopes = Set.of("tickets:read", "tickets:write", "tickets:assign", "approvals:decide");
        Arbitrary<Actor> plausible = Arbitraries.of(
                requesterA,
                staffA,
                supervisorA,
                agentStaffA,
                Actor.agent(TENANT_A, SUPERVISOR_A, Role.SUPERVISOR, "claude-playground", allScopes),
                Actor.agent(TENANT_A, REQUESTER_A, Role.REQUESTER, "claude-playground", allScopes),
                staffB,
                supervisorB);
        Arbitrary<Actor> random = Combinators.combine(
                        Arbitraries.of(ActorType.values()),
                        Arbitraries.of(TENANT_A, TENANT_B),
                        Arbitraries.of(REQUESTER_A, STAFF_A, SUPERVISOR_A, STAFF_B, SUPERVISOR_B),
                        Arbitraries.of(Role.values()))
                .as((type, tenant, user, role) -> new Actor(
                        type, tenant, user, role, type == ActorType.AGENT ? "random-agent" : null, allScopes));
        Arbitrary<Actor> actors = Arbitraries.frequencyOf(Tuple.of(4, plausible), Tuple.of(1, random));
        // CANCEL and REJECT end or rewind a sequence; they stay in the mix but rarer, so more sequences reach a
        // decision.
        Arbitrary<TicketCommand> commands = Arbitraries.frequency(
                Tuple.of(3, TicketCommand.ASSIGN),
                Tuple.of(3, TicketCommand.START),
                Tuple.of(3, TicketCommand.REQUEST_COMPLETION),
                Tuple.of(3, TicketCommand.APPROVE_COMPLETION),
                Tuple.of(1, TicketCommand.REJECT_COMPLETION),
                Tuple.of(1, TicketCommand.CANCEL));
        return Combinators.combine(commands, actors).as(Step::new).list();
    }
}
