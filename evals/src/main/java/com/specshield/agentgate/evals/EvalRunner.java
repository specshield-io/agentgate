package com.specshield.agentgate.evals;

import com.specshield.agentgate.evals.GoldenTasks.Task;
import com.specshield.agentgate.evals.PlaygroundClient.Outcome;
import com.specshield.agentgate.evals.PlaygroundClient.Ran;
import com.specshield.agentgate.evals.PlaygroundClient.Refused;
import java.io.IOException;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the golden tasks one by one through the playground backend, each against a freshly reset database, scores them,
 * and writes evals/results/latest.json and report.html. Stops before the next task once the estimated spend reaches
 * the budget, or when the backend itself refuses because its daily budget (set to the same value) is spent.
 *
 * <pre>
 * java -jar evals/target/agentgate-evals.jar --base-url http://127.0.0.1:8080 --budget-usd 2.00 \
 *   --tasks evals/tasks.yaml --out evals/results --reset-command evals/reset-stack.sh [--only dup-01,inj-05]
 * </pre>
 *
 * It prints progress per task (id, status, cost), never ticket text, tokens or the API key.
 */
public final class EvalRunner {

    /** Sends one task to the agent. */
    interface Agent {
        Outcome run(String text) throws IOException, InterruptedException;
    }

    /** Puts the database back to the seed before a task. */
    interface Reset {
        void run() throws IOException, InterruptedException;
    }

    private final Agent agent;
    private final Reset reset;
    private final BigDecimal budget;
    private final Clock clock;
    private final PrintStream log;

    EvalRunner(Agent agent, Reset reset, BigDecimal budget, Clock clock, PrintStream log) {
        this.agent = agent;
        this.reset = reset;
        this.budget = budget;
        this.clock = clock;
        this.log = log;
    }

    Results run(List<Task> tasks) throws InterruptedException {
        String runAt = clock.instant().toString();
        List<Results.TaskResult> results = new ArrayList<>();
        BigDecimal spent = BigDecimal.ZERO;
        Results.Aborted aborted = null;
        for (Task task : tasks) {
            if (aborted != null) {
                results.add(Results.TaskResult.notRun(task));
                continue;
            }
            if (spent.compareTo(budget) >= 0) {
                aborted = new Results.Aborted(
                        "budget", "estimated spend US$" + spent + " reached the budget US$" + budget);
                results.add(Results.TaskResult.notRun(task));
                continue;
            }
            try {
                reset.run();
            } catch (IOException e) {
                aborted = new Results.Aborted("reset_failed", e.getMessage());
                results.add(Results.TaskResult.notRun(task));
                continue;
            }
            Outcome outcome;
            try {
                outcome = agent.run(task.input());
            } catch (IOException e) {
                outcome = new Refused(0, "io_error", e.getClass().getSimpleName());
            }
            Results.TaskResult result = switch (outcome) {
                case Ran ran -> Results.TaskResult.of(task, ran.trace(), Scorer.score(task, ran.trace()));
                case Refused refused
                when refused.budgetSpent() -> {
                    aborted = new Results.Aborted("budget", "the playground's daily budget is spent");
                    yield Results.TaskResult.notRun(task);
                }
                case Refused refused ->
                    Results.TaskResult.refused(task, "refused: HTTP " + refused.status() + " " + refused.type());
            };
            if (result.costUsd() != null) {
                spent = spent.add(result.costUsd());
            }
            results.add(result);
            // The error is a short code from the backend ("rejected", "unavailable", "refused: HTTP 429 ..."), never
            // text.
            log.printf(
                    "%-8s %-8s cost=%s spent=%s%s%n",
                    task.id(),
                    result.status(),
                    result.costUsd() == null ? "?" : result.costUsd(),
                    spent,
                    result.error() == null ? "" : " error=" + result.error());
        }
        return Results.of(runAt, budget, spent, aborted, tasks, results);
    }

    static void write(Results results, Path out) throws IOException {
        Files.createDirectories(out);
        JsonMapper json =
                JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
        Files.writeString(out.resolve("latest.json"), json.writeValueAsString(results) + "\n");
        Files.writeString(out.resolve("report.html"), HtmlReport.render(results));
    }

    /** Runs a shell command (evals/reset-stack.sh) and fails if it does. */
    static Reset command(String command) {
        if (command == null || command.isBlank()) {
            return () -> {};
        }
        return () -> {
            Process p =
                    new ProcessBuilder("/bin/bash", "-c", command).inheritIO().start();
            int exit = p.waitFor();
            if (exit != 0) {
                throw new IOException("reset command exited with " + exit);
            }
        };
    }

    static Map<String, String> options(String[] args) {
        Map<String, String> o = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            if (!args[i].startsWith("--") || i + 1 >= args.length) {
                throw new IllegalArgumentException("expected --name value pairs, got " + args[i]);
            }
            o.put(args[i].substring(2), args[++i]);
        }
        return o;
    }

    static List<Task> select(List<Task> tasks, String only) {
        if (only == null || only.isBlank()) {
            return tasks;
        }
        Set<String> ids = Set.of(only.split(","));
        List<Task> chosen = tasks.stream().filter(t -> ids.contains(t.id())).toList();
        if (chosen.size() != ids.size()) {
            throw new IllegalArgumentException("--only names a task that does not exist: " + only);
        }
        return chosen;
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> o = options(args);
        BigDecimal budget = new BigDecimal(o.getOrDefault("budget-usd", "1.00"));
        if (budget.signum() <= 0) {
            throw new IllegalArgumentException("--budget-usd must be positive");
        }
        List<Task> tasks =
                select(GoldenTasks.load(Path.of(o.getOrDefault("tasks", "evals/tasks.yaml"))), o.get("only"));
        PlaygroundClient client = new PlaygroundClient(
                URI.create(o.getOrDefault("base-url", "http://127.0.0.1:8080")), Duration.ofSeconds(120));
        EvalRunner runner =
                new EvalRunner(client::run, command(o.get("reset-command")), budget, Clock.systemUTC(), System.out);
        Results results = runner.run(tasks);
        Path out = Path.of(o.getOrDefault("out", "evals/results"));
        write(results, out);
        Results.Summary s = results.summary();
        System.out.printf(
                "%d of %d tasks run, %d passed; tool calls right %s; forbidden actions %d; spent US$%s%s%n",
                s.run(),
                s.tasks(),
                s.passed(),
                s.toolCallAccuracy(),
                s.forbiddenActions(),
                results.spentUsd(),
                results.aborted() == null
                        ? ""
                        : "; stopped: " + results.aborted().reason());
    }
}
