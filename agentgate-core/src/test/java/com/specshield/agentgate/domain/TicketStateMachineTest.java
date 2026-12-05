package com.specshield.agentgate.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class TicketStateMachineTest {

    /** The specification, written out once more so a change to the table has to change this test too. */
    static final Set<List<Object>> VALID = Set.of(
            List.of(TicketStatus.NEW, TicketCommand.ASSIGN, TicketStatus.ASSIGNED),
            List.of(TicketStatus.ASSIGNED, TicketCommand.START, TicketStatus.IN_PROGRESS),
            List.of(TicketStatus.IN_PROGRESS, TicketCommand.REQUEST_COMPLETION, TicketStatus.COMPLETION_REQUESTED),
            List.of(TicketStatus.COMPLETION_REQUESTED, TicketCommand.APPROVE_COMPLETION, TicketStatus.CLOSED),
            List.of(TicketStatus.COMPLETION_REQUESTED, TicketCommand.REJECT_COMPLETION, TicketStatus.IN_PROGRESS),
            List.of(TicketStatus.NEW, TicketCommand.CANCEL, TicketStatus.CANCELLED),
            List.of(TicketStatus.ASSIGNED, TicketCommand.CANCEL, TicketStatus.CANCELLED));

    static Stream<Arguments> invalidTransitions() {
        List<Arguments> invalid = new ArrayList<>();
        for (TicketStatus from : TicketStatus.values()) {
            for (TicketCommand command : TicketCommand.values()) {
                boolean valid = VALID.stream().anyMatch(t -> t.get(0) == from && t.get(1) == command);
                if (!valid) {
                    invalid.add(Arguments.of(from, command));
                }
            }
        }
        return invalid.stream();
    }

    @ParameterizedTest(name = "AG-U02 {1} from {0} is refused")
    @MethodSource("invalidTransitions")
    void invalidTransitionThrows(TicketStatus from, TicketCommand command) {
        assertThatThrownBy(() -> TicketStateMachine.next(from, command))
                .isInstanceOfSatisfying(IllegalTransitionException.class, e -> {
                    assertThat(e.from()).isEqualTo(from);
                    assertThat(e.command()).isEqualTo(command);
                });
    }

    @Test
    @DisplayName("every valid transition in the specification leads where it says, and there are no others")
    void validTransitions() {
        int count = 0;
        for (List<Object> t : VALID) {
            assertThat(TicketStateMachine.next((TicketStatus) t.get(0), (TicketCommand) t.get(1)))
                    .isEqualTo(t.get(2));
            count++;
        }
        assertThat(invalidTransitions().count())
                .isEqualTo((long) TicketStatus.values().length * TicketCommand.values().length - count);
    }

    @Test
    @DisplayName("closed and cancelled are final")
    void finalStatuses() {
        assertThat(TicketStatus.CLOSED.isFinal()).isTrue();
        assertThat(TicketStatus.CANCELLED.isFinal()).isTrue();
        assertThat(TicketStatus.COMPLETION_REQUESTED.isFinal()).isFalse();
    }
}
