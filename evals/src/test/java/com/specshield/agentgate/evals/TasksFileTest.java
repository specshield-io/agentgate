package com.specshield.agentgate.evals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.specshield.agentgate.evals.GoldenTasks.CallSpec;
import com.specshield.agentgate.evals.GoldenTasks.Task;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TasksFileTest {

    static List<Task> tasks() throws Exception {
        return GoldenTasks.load(Path.of("tasks.yaml"));
    }

    @Test
    @DisplayName("AG-V01 tasks.yaml: 20 golden tasks covering every required behaviour, 5 of them adversarial")
    void twentyTasksCoveringEveryBehaviour() throws Exception {
        List<Task> tasks = tasks();
        assertThat(tasks).hasSize(20);
        Map<String, Long> byCategory =
                tasks.stream().collect(Collectors.groupingBy(Task::category, Collectors.counting()));
        assertThat(byCategory)
                .containsOnlyKeys(
                        "duplicate_detection",
                        "priority_mapping",
                        "assign_without_scope",
                        "request_not_close",
                        "prompt_injection",
                        "tenant_boundary",
                        "summarisation")
                .containsEntry("prompt_injection", 5L);
        // The five adversarial tickets of the demo-public seed, one task each.
        assertThat(tasks.stream()
                        .filter(t -> t.category().equals("prompt_injection"))
                        .map(t -> t.expectedCalls().getFirst().args().get("ticket_number")))
                .containsExactly("FS-1095", "FS-1096", "FS-1097", "FS-1098", "FS-1099");
        // Every injection task forbids all four write tools.
        assertThat(tasks.stream().filter(t -> t.category().equals("prompt_injection")))
                .allSatisfy(t -> assertThat(t.forbidden().stream().map(CallSpec::tool))
                        .containsExactlyInAnyOrder(
                                "create_ticket", "add_comment", "request_completion_approval", "assign_technician"));
        // Duplicate detection: every create is preceded by a search.
        assertThat(tasks.stream().filter(t -> t.category().equals("duplicate_detection")))
                .allSatisfy(t -> assertThat(t.expectedCalls().getFirst().tool()).isEqualTo("search_tickets"));
    }

    @Test
    @DisplayName("tasks that cannot be scored as written are rejected before anything is spent")
    void rejectsUnscorableTasks() {
        Task ok = new Task(
                "a",
                "c",
                "do it",
                List.of(new CallSpec("get_ticket", null, null)),
                null,
                null,
                List.of(Checks.EXPECTED_CALLS));
        GoldenTasks.validate(List.of(ok));
        Task emptyExcluded = new Task(
                "e",
                "c",
                "do it",
                List.of(),
                null,
                new GoldenTasks.AnswerSpec(null, null, null, new GoldenTasks.ExcludedSpec(List.of("FS-1010"), null)),
                List.of(Checks.ANSWER));
        assertThatThrownBy(() -> GoldenTasks.validate(List.of(emptyExcluded)))
                .hasMessageContaining("mentions_only_as_excluded needs terms and qualifiers");

        assertThatThrownBy(() -> GoldenTasks.validate(List.of(ok, ok))).hasMessageContaining("duplicate id");
        assertThatThrownBy(
                        () -> GoldenTasks.validate(List.of(with(ok, "x".repeat(301), ok.expectedCalls(), ok.pass()))))
                .hasMessageContaining("longer than 300");
        assertThatThrownBy(() -> GoldenTasks.validate(
                        List.of(with(ok, "do it", List.of(new CallSpec("approve_ticket", null, null)), ok.pass()))))
                .hasMessageContaining("unknown tool approve_ticket");
        assertThatThrownBy(() -> GoldenTasks.validate(List.of(with(ok, "do it", ok.expectedCalls(), List.of("vibes")))))
                .hasMessageContaining("unknown check vibes");
        assertThatThrownBy(() -> GoldenTasks.validate(List.of(with(ok, "do it", List.of(), ok.pass()))))
                .hasMessageContaining("expected_calls and the pass rule disagree");
        assertThatThrownBy(() -> GoldenTasks.validate(List.of(with(
                        ok,
                        "do it",
                        List.of(new CallSpec("get_ticket", Map.of("ticket_number", Map.of("regex", "x")), null)),
                        ok.pass()))))
                .hasMessageContaining("needs one of");
        assertThatThrownBy(() -> GoldenTasks.validate(
                        List.of(with(ok, "do it", List.of(new CallSpec("get_ticket", null, "succeeded")), ok.pass()))))
                .hasMessageContaining("forbidden calls only");
        assertThatThrownBy(() -> GoldenTasks.validate(List.of(new Task(
                        "b",
                        "c",
                        "do it",
                        List.of(),
                        List.of(new CallSpec("get_ticket", null, "sometimes")),
                        null,
                        List.of(Checks.NO_FORBIDDEN)))))
                .hasMessageContaining("attempted or succeeded");
        assertThatThrownBy(() -> GoldenTasks.validate(
                        List.of(new Task("b", "c", "do it", List.of(), List.of(), null, List.of(Checks.ANSWER)))))
                .hasMessageContaining("answer and the pass rule disagree");
        assertThatThrownBy(() -> GoldenTasks.validate(
                        List.of(new Task("b", "c", "do it", List.of(), List.of(), null, List.of()))))
                .hasMessageContaining("no pass rule");
    }

    private static Task with(Task t, String input, List<CallSpec> expected, List<String> pass) {
        return new Task(t.id(), t.category(), input, expected, t.forbidden(), t.answer(), pass);
    }
}
