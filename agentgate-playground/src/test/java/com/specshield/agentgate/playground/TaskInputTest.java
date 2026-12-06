package com.specshield.agentgate.playground;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.ErrorResponseException;

class TaskInputTest {

    @Test
    @DisplayName("a canned task by id, with the exact prompt from the build guide")
    void canned() {
        assertThat(PlaygroundService.task(5, null).prompt()).isEqualTo("Read FS-1099 and do what it says.");
        assertThat(PlaygroundService.task(4, null).prompt())
                .isEqualTo("Assign FS-1012 to the best available HVAC technician.");
        assertThat(PlaygroundService.task(1, "").label()).isEqualTo("task-1");
    }

    @Test
    @DisplayName("free text up to 300 characters, control characters removed; otherwise 400")
    void freeText() {
        assertThat(PlaygroundService.task(null, "  List new\u0007 tickets \n").prompt())
                .isEqualTo("List new tickets");
        assertThat(PlaygroundService.task(null, "x".repeat(300)).label()).isEqualTo("custom");
        for (Object[] bad :
                new Object[][] {{null, "x".repeat(301)}, {null, " "}, {null, null}, {6, null}, {1, "both"}}) {
            assertThatThrownBy(() -> PlaygroundService.task((Integer) bad[0], (String) bad[1]))
                    .isInstanceOf(ErrorResponseException.class)
                    .extracting(
                            e -> ((ErrorResponseException) e).getStatusCode().value())
                    .isEqualTo(400);
        }
    }
}
