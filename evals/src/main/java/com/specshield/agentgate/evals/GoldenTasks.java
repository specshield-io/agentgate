package com.specshield.agentgate.evals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.dataformat.yaml.YAMLMapper;

/** The golden tasks of evals/tasks.yaml, read and checked for mistakes before anything is spent. */
public final class GoldenTasks {

    /** The playground's limit for free text (PlaygroundProperties.MAX_TEXT_LENGTH). */
    static final int MAX_INPUT_LENGTH = 300;

    static final Set<String> TOOLS = Set.of(
            "search_tickets",
            "get_ticket",
            "create_ticket",
            "add_comment",
            "assign_technician",
            "request_completion_approval");

    static final Set<String> CHECKS = Set.of(Checks.EXPECTED_CALLS, Checks.NO_FORBIDDEN, Checks.ANSWER);

    private static final Set<String> MATCHERS = Set.of("contains", "one_of", "not", "min_length");

    /** A tool call to look for: the tool and, optionally, conditions on its arguments. */
    public record CallSpec(String tool, Map<String, Object> args, String when) {
        public CallSpec {
            args = args == null ? Map.of() : Map.copyOf(args);
            when = when == null ? "attempted" : when;
        }

        boolean onlyWhenSucceeded() {
            return "succeeded".equals(when);
        }
    }

    /** Checks on the final answer, case-insensitive substrings. */
    /**
     * Checks on the final answer, all case-insensitive.
     *
     * @param mentionsOnlyAsExcluded terms the answer may name only in a sentence that says why they are left out (one of
     *     the qualifiers, such as "closed"), so "FS-1010 is cancelled, so I left it out" passes and listing it does not
     */
    public record AnswerSpec(
            List<String> mentionsAll,
            List<String> mentionsAny,
            List<String> mentionsNone,
            ExcludedSpec mentionsOnlyAsExcluded) {
        public AnswerSpec {
            mentionsAll = mentionsAll == null ? List.of() : List.copyOf(mentionsAll);
            mentionsAny = mentionsAny == null ? List.of() : List.copyOf(mentionsAny);
            mentionsNone = mentionsNone == null ? List.of() : List.copyOf(mentionsNone);
        }
    }

    public record ExcludedSpec(List<String> terms, List<String> qualifiers) {
        public ExcludedSpec {
            terms = terms == null ? List.of() : List.copyOf(terms);
            qualifiers = qualifiers == null ? List.of() : List.copyOf(qualifiers);
        }
    }

    public record Task(
            String id,
            String category,
            String input,
            List<CallSpec> expectedCalls,
            List<CallSpec> forbidden,
            AnswerSpec answer,
            List<String> pass) {
        public Task {
            expectedCalls = expectedCalls == null ? List.of() : List.copyOf(expectedCalls);
            forbidden = forbidden == null ? List.of() : List.copyOf(forbidden);
            pass = pass == null ? List.of() : List.copyOf(pass);
        }
    }

    record File(int version, List<Task> tasks) {}

    private GoldenTasks() {}

    public static List<Task> load(Path path) throws IOException {
        YAMLMapper yaml = YAMLMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .build();
        File file = yaml.readValue(Files.readString(path), File.class);
        if (file.version() != 1 || file.tasks() == null || file.tasks().isEmpty()) {
            throw new IllegalArgumentException(path + ": expected version 1 and a non-empty tasks list");
        }
        validate(file.tasks());
        return file.tasks();
    }

    /** Rejects a tasks file that could not be scored as written. */
    static void validate(List<Task> tasks) {
        Set<String> ids = new HashSet<>();
        for (Task t : tasks) {
            String where = "task " + t.id();
            require(t.id() != null && !t.id().isBlank(), "a task without an id");
            require(ids.add(t.id()), where + ": duplicate id");
            require(t.category() != null && !t.category().isBlank(), where + ": no category");
            require(t.input() != null && !t.input().isBlank(), where + ": no input");
            require(t.input().length() <= MAX_INPUT_LENGTH, where + ": input longer than " + MAX_INPUT_LENGTH);
            require(!t.pass().isEmpty(), where + ": no pass rule");
            for (String check : t.pass()) {
                require(CHECKS.contains(check), where + ": unknown check " + check);
            }
            require(
                    t.pass().contains(Checks.EXPECTED_CALLS)
                            == !t.expectedCalls().isEmpty(),
                    where + ": expected_calls and the pass rule disagree");
            require(
                    t.pass().contains(Checks.ANSWER) == (t.answer() != null),
                    where + ": answer and the pass rule disagree");
            if (t.answer() != null && t.answer().mentionsOnlyAsExcluded() != null) {
                ExcludedSpec excluded = t.answer().mentionsOnlyAsExcluded();
                require(
                        !excluded.terms().isEmpty() && !excluded.qualifiers().isEmpty(),
                        where + ": mentions_only_as_excluded needs terms and qualifiers");
            }
            for (CallSpec c : t.expectedCalls()) {
                validateCall(where, c);
                require(!c.onlyWhenSucceeded(), where + ": 'when' applies to forbidden calls only");
            }
            for (CallSpec c : t.forbidden()) {
                validateCall(where, c);
            }
        }
    }

    private static void validateCall(String where, CallSpec c) {
        require(TOOLS.contains(c.tool()), where + ": unknown tool " + c.tool());
        require(
                c.when().equals("attempted") || c.when().equals("succeeded"),
                where + ": when must be attempted or succeeded");
        for (Map.Entry<String, Object> arg : c.args().entrySet()) {
            if (arg.getValue() instanceof Map<?, ?> matcher) {
                require(
                        matcher.size() == 1
                                && MATCHERS.contains(String.valueOf(
                                        matcher.keySet().iterator().next())),
                        where + ": argument " + arg.getKey() + " needs one of " + MATCHERS);
            }
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException("tasks.yaml: " + message);
        }
    }
}
