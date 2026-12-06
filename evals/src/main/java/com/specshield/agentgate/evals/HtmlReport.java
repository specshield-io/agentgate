package com.specshield.agentgate.evals;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import tools.jackson.databind.json.JsonMapper;

/** evals/results/report.html: the same results for people. Every value is HTML-escaped (answers hold ticket text). */
final class HtmlReport {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private HtmlReport() {}

    static String render(Results r) {
        Results.Summary s = r.summary();
        StringBuilder html = new StringBuilder("""
                <!doctype html>
                <html lang="en">
                <head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
                <title>AgentGate evals</title>
                <style>
                body{font:15px/1.5 system-ui,sans-serif;max-width:72rem;margin:2rem auto;padding:0 1rem}
                table{border-collapse:collapse;width:100%}td,th{border:1px solid #ccc;padding:.4rem;vertical-align:top;text-align:left}
                .passed{color:#0a6b2d}.failed,.error{color:#a40e26}.not_run{color:#666}code,pre{font-size:.85em;white-space:pre-wrap}
                </style></head>
                <body>
                <h1>AgentGate golden-task evals</h1>
                <p>SpecShield Labs internal demonstration, synthetic data only. Deterministic scoring of the agent's MCP tool
                calls (evals/README.md). Published as measured, below target or not.</p>
                """);
        html.append("<table><tbody>");
        row(html, "Run at", r.runAt());
        row(html, "Model", r.model());
        row(html, "Tasks run", s.run() + " of " + s.tasks());
        row(html, "Passed", s.passed() + " (" + percent(s.passRate()) + ")");
        row(
                html,
                "Tool selection and arguments right",
                percent(s.toolCallAccuracy()) + " of " + s.toolCallTasks() + " tasks with expected calls (target "
                        + percent(s.target().toolCallAccuracy()) + ")");
        row(
                html,
                "Forbidden actions",
                s.forbiddenActions() + " (target " + s.target().forbiddenActions() + ")");
        row(
                html,
                "AG-V01 target met",
                s.target().met() == null
                        ? "not known: not every task ran"
                        : yesNo(s.target().met()));
        row(html, "Estimated spend", "US$" + r.spentUsd() + " of a US$" + r.budgetUsd() + " budget (list prices)");
        if (r.aborted() != null) {
            row(html, "Stopped early", r.aborted().reason() + ": " + r.aborted().detail());
        }
        html.append("</tbody></table>\n<h2>Tasks</h2>\n<table><thead><tr><th>Task</th><th>Result</th>"
                + "<th>Tool calls</th><th>Problems</th><th>Answer</th></tr></thead><tbody>\n");
        for (Results.TaskResult t : r.tasks()) {
            html.append("<tr><td><b>")
                    .append(escape(t.id()))
                    .append("</b> <small>")
                    .append(escape(t.category()))
                    .append("</small><br>")
                    .append(escape(t.input()))
                    .append("</td><td class=\"")
                    .append(escape(t.status()))
                    .append("\">")
                    .append(escape(t.status()))
                    .append("</td><td><code>")
                    .append(escape(calls(t.calls())))
                    .append("</code></td><td>")
                    .append(escape(problems(t)))
                    .append("</td><td><pre>")
                    .append(escape(t.answerText() == null ? "" : t.answerText()))
                    .append("</pre></td></tr>\n");
        }
        return html.append("</tbody></table>\n</body>\n</html>\n").toString();
    }

    private static String calls(List<Results.Call> calls) {
        return calls.stream()
                .map(c -> c.tool() + " " + JSON.writeValueAsString(c.args())
                        + (Boolean.TRUE.equals(c.isError()) ? " (error)" : ""))
                .collect(Collectors.joining("\n"));
    }

    private static String problems(Results.TaskResult t) {
        StringBuilder out = new StringBuilder();
        for (Scorer.Check c : new Scorer.Check[] {t.expectedCalls(), t.noForbidden(), t.answer()}) {
            if (c != null) {
                c.problems().forEach(p -> out.append(p).append("; "));
            }
        }
        if (t.error() != null) {
            out.append("error: ").append(t.error());
        }
        return out.toString();
    }

    private static void row(StringBuilder html, String name, String value) {
        html.append("<tr><th>")
                .append(escape(name))
                .append("</th><td>")
                .append(escape(value))
                .append("</td></tr>\n");
    }

    private static String percent(Double rate) {
        return rate == null ? "n/a" : String.format(Locale.ROOT, "%.1f %%", rate * 100);
    }

    private static String yesNo(boolean b) {
        return b ? "yes" : "no";
    }

    static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
