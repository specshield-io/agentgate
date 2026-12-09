package com.specshield.agentgate.playground;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.ObjectMappers;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.errors.AnthropicInvalidDataException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.BadRequestException;
import com.anthropic.errors.InternalServerException;
import com.anthropic.errors.OverloadedException;
import com.anthropic.errors.PermissionDeniedException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.errors.SseException;
import com.anthropic.errors.UnauthorizedException;
import com.anthropic.helpers.BetaMessageAccumulator;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaFallbackMessageIterationUsage;
import com.anthropic.models.beta.messages.BetaMcpToolResultBlock;
import com.anthropic.models.beta.messages.BetaMcpToolUseBlock;
import com.anthropic.models.beta.messages.BetaMcpToolset;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaMessageDeltaUsage;
import com.anthropic.models.beta.messages.BetaMessageIterationUsage;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaRawContentBlockDeltaEvent;
import com.anthropic.models.beta.messages.BetaRawContentBlockStartEvent;
import com.anthropic.models.beta.messages.BetaRawMessageStreamEvent;
import com.anthropic.models.beta.messages.BetaRequestMcpServerUrlDefinition;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.BetaTextBlock;
import com.anthropic.models.beta.messages.BetaThinkingConfigAdaptive;
import com.anthropic.models.beta.messages.BetaToolChoiceAuto;
import com.anthropic.models.beta.messages.BetaUsage;
import com.anthropic.models.beta.messages.MessageCreateParams;
import com.specshield.agentgate.playground.Pricing.Tokens;
import com.specshield.agentgate.playground.TraceEvent.Usage;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

/**
 * One playground run against the Claude Messages API (beta), streamed: Claude calls AgentGate's MCP server through the
 * MCP connector with a fresh 10-minute token, and every mcp_tool_use, mcp_tool_result and text block is passed on as
 * it arrives. Checks stop_reason before reading content; handles pause_turn (continue), refusal (friendly message) and
 * typed SDK errors (friendly message). Never logs prompts, ticket text, tokens or the API key.
 */
final class PlaygroundAgent {

    static final String MCP_SERVER = "agentgate";

    /** pause_turn continuations of one run (the server-side tool loop hit its iteration limit). */
    static final int MAX_CONTINUATIONS = 3;

    static final int SUMMARY_LENGTH = 400;

    static final String MSG_BUSY = "Claude is getting too many requests right now. Please try again in a minute.";
    static final String MSG_UNAVAILABLE =
            "Claude is temporarily unavailable. Please try again in a few minutes, or watch the recorded run.";
    static final String MSG_MISCONFIGURED = "The playground is not configured correctly right now. Please try later.";
    static final String MSG_REJECTED = "Claude could not accept this request. Try one of the canned tasks.";
    static final String MSG_INTERRUPTED = "The answer was cut off mid-stream. Please run the task again.";
    static final String MSG_TIMEOUT = "The run took longer than 60 seconds and was stopped.";
    static final String MSG_FAILED = "Something went wrong while running the task. Please try again.";
    static final String MSG_REFUSAL =
            "Claude declined this request, so nothing was changed. Try one of the canned tasks or rephrase yours.";

    private static final Logger log = LoggerFactory.getLogger(PlaygroundAgent.class);

    private final AnthropicClient client;
    private final PlaygroundProperties properties;
    private final Pricing pricing;
    private final JsonMapper json;

    PlaygroundAgent(AnthropicClient client, PlaygroundProperties properties, Pricing pricing, JsonMapper json) {
        this.client = client;
        this.properties = properties;
        this.pricing = pricing;
        this.json = json;
    }

    /** The request for one run, as AG-P01 checks it on the wire. */
    MessageCreateParams params(String prompt, String mcpToken) {
        return MessageCreateParams.builder()
                .model(properties.model())
                .maxTokens(properties.maxTokens())
                .system(CannedTasks.SYSTEM_PROMPT)
                .thinking(BetaThinkingConfigAdaptive.builder().build())
                .outputConfig(BetaOutputConfig.builder()
                        .effort(BetaOutputConfig.Effort.LOW)
                        .build())
                // Auto only: forced tool choice is not supported on this model.
                .toolChoice(BetaToolChoiceAuto.builder().build())
                .addMcpServer(BetaRequestMcpServerUrlDefinition.builder()
                        .name(MCP_SERVER)
                        .url(properties.mcpUrl().toString())
                        .authorizationToken(mcpToken)
                        .build())
                .addTool(BetaMcpToolset.builder().mcpServerName(MCP_SERVER).build())
                .fallbacksDefault()
                .addBeta(AnthropicBeta.MCP_CLIENT_2025_11_20)
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                .addUserMessage(prompt)
                .build();
    }

    /**
     * Stops a run from another thread by closing its open stream. It does not interrupt: the SDK treats an interrupted
     * call as an I/O error and retries it. A call still waiting for response headers ends at the SDK's own timeout;
     * the visitor is not kept waiting for that ({@link PlaygroundService#run}).
     */
    static final class Control {
        private final AtomicBoolean expired = new AtomicBoolean();
        private final AtomicReference<StreamResponse<?>> stream = new AtomicReference<>();

        void expire() {
            if (expired.compareAndSet(false, true)) {
                StreamResponse<?> open = stream.get();
                if (open != null) {
                    open.close();
                }
            }
        }

        boolean expired() {
            return expired.get();
        }
    }

    /** What a run cost and how it ended, for the ledger and the log. */
    record Outcome(String stopReason, Usage usage, BigDecimal costUsd) {}

    Outcome run(String prompt, String mcpToken, Consumer<TraceEvent> sink, Control control) {
        List<Tokens> passes = new ArrayList<>();
        String stopReason = "error";
        MessageCreateParams params = params(prompt, mcpToken);
        long indexOffset = 0;
        try {
            // Every pass ends in break or throw, except a PAUSE_TURN while turn < MAX_CONTINUATIONS: at most
            // MAX_CONTINUATIONS + 1 passes.
            for (int turn = 0; ; turn++) {
                Pass pass = new Pass(sink, indexOffset);
                try (StreamResponse<BetaRawMessageStreamEvent> stream =
                        client.beta().messages().createStreaming(params)) {
                    control.stream.set(stream);
                    if (control.expired()) {
                        throw new Expired();
                    }
                    stream.stream().forEach(pass::accept);
                } catch (RuntimeException e) {
                    passes.addAll(pass.tokensSoFar());
                    throw control.expired() ? new Expired() : e;
                } finally {
                    control.stream.set(null);
                }
                if (control.expired()) {
                    // Closing the stream ends the iteration quietly: the run was stopped, not finished.
                    passes.addAll(pass.tokensSoFar());
                    throw new Expired();
                }
                if (!pass.finished()) {
                    passes.addAll(pass.tokensSoFar());
                    throw new StreamEndedEarly();
                }
                BetaMessage message = pass.message();
                passes.addAll(tokensOf(message, pass.deltaIterations()));
                BetaStopReason reason = message.stopReason().orElse(null);
                stopReason = reason == null ? "unknown" : reason.asString();
                if (BetaStopReason.REFUSAL.equals(reason)) {
                    sink.accept(new TraceEvent.Refusal(
                            MSG_REFUSAL,
                            message.stopDetails()
                                    .flatMap(d -> d.category())
                                    .map(Object::toString)
                                    .orElse(null)));
                    break;
                }
                if (BetaStopReason.PAUSE_TURN.equals(reason) && turn < MAX_CONTINUATIONS && !control.expired()) {
                    // The server-side tool loop paused: send the turn back unchanged and let Claude continue.
                    params = params.toBuilder().addMessage(message).build();
                    indexOffset += message.content().size();
                    continue;
                }
                break;
            }
        } catch (Expired e) {
            stopReason = "timeout";
            sink.accept(new TraceEvent.Failure(MSG_TIMEOUT, "timeout"));
        } catch (RuntimeException e) {
            stopReason = "error";
            sink.accept(failure(e));
        }
        Usage usage = sum(passes);
        BigDecimal cost = pricing.cost(passes);
        sink.accept(new TraceEvent.Done(stopReason, properties.model(), usage, cost.toPlainString(), true));
        return new Outcome(stopReason, usage, cost);
    }

    /**
     * Typed SDK errors become a friendly message. The log gets the status code and, for API errors, Anthropic's error
     * type, request id and message ({@link #describe}): never the key, the token or the visitor's task.
     */
    private static final Pattern URL = Pattern.compile("https?://\\S+");

    static final int MAX_LOGGED_MESSAGE = 300;

    /**
     * Anthropic's error type, request id and message, for diagnosis (for example "credit balance is too low"). URLs
     * are replaced, because a connector error can name the public MCP URL (the evals' tunnel); the message is cut to
     * {@value #MAX_LOGGED_MESSAGE} characters.
     */
    static String describe(AnthropicServiceException e) {
        String type = e.errorType().map(Object::toString).orElse("unknown");
        String requestId = e.requestId().orElse("none");
        String message = e.apiMessage()
                .map(m -> URL.matcher(m).replaceAll("<url>"))
                .map(m -> m.length() > MAX_LOGGED_MESSAGE ? m.substring(0, MAX_LOGGED_MESSAGE) + "..." : m)
                .orElse("");
        return "type=" + type + " request_id=" + requestId + " message=\"" + message + "\"";
    }

    TraceEvent.Failure failure(RuntimeException e) {
        return switch (e) {
            case StreamEndedEarly _ -> {
                log.warn("playground stream ended before message_stop");
                yield new TraceEvent.Failure(MSG_INTERRUPTED, "stream_error");
            }
            case SseException s -> {
                log.warn("playground stream failed mid-answer: {}", s.getClass().getSimpleName());
                yield new TraceEvent.Failure(MSG_INTERRUPTED, "stream_error");
            }
            case RateLimitException r -> {
                log.warn("anthropic rate limit after retries: {} {}", r.statusCode(), describe(r));
                yield new TraceEvent.Failure(MSG_BUSY, "rate_limited");
            }
            case OverloadedException o -> {
                log.warn("anthropic overloaded after retries: {} {}", o.statusCode(), describe(o));
                yield new TraceEvent.Failure(MSG_UNAVAILABLE, "unavailable");
            }
            case InternalServerException i -> {
                log.warn("anthropic server error after retries: {} {}", i.statusCode(), describe(i));
                yield new TraceEvent.Failure(MSG_UNAVAILABLE, "unavailable");
            }
            case UnauthorizedException u -> {
                log.error("anthropic rejected the API key: {} {}", u.statusCode(), describe(u));
                yield new TraceEvent.Failure(MSG_MISCONFIGURED, "misconfigured");
            }
            case PermissionDeniedException p -> {
                log.error("anthropic denied the request: {} {}", p.statusCode(), describe(p));
                yield new TraceEvent.Failure(MSG_MISCONFIGURED, "misconfigured");
            }
            case BadRequestException b -> {
                log.warn("anthropic rejected the request: {} {}", b.statusCode(), describe(b));
                yield new TraceEvent.Failure(MSG_REJECTED, "rejected");
            }
            case AnthropicServiceException a -> {
                log.warn("anthropic error: {} {}", a.statusCode(), describe(a));
                yield new TraceEvent.Failure(a.statusCode() >= 500 ? MSG_UNAVAILABLE : MSG_FAILED, "upstream_error");
            }
            default -> {
                log.warn("playground run failed: {}", e.getClass().getSimpleName());
                yield new TraceEvent.Failure(MSG_FAILED, "failed");
            }
        };
    }

    /**
     * Per-pass billing truth: usage.iterations when the API reports it (fallbacks), else the top-level usage. The
     * iterations are read from the final message_delta event: the SDK's accumulator (3.17) keeps only some of them.
     */
    List<Tokens> tokensOf(BetaMessage message, List<BetaMessageDeltaUsage.Iteration> deltaIterations) {
        BetaUsage usage = message.usage();
        List<Tokens> iterations;
        try {
            iterations = new ArrayList<>();
            for (BetaMessageDeltaUsage.Iteration it : deltaIterations) {
                if (it.isMessage()) {
                    iterations.add(tokens(it.asMessage(), message));
                } else if (it.isFallbackMessage()) {
                    iterations.add(tokens(it.asFallbackMessage()));
                }
            }
            if (iterations.isEmpty()) {
                for (BetaUsage.Iteration it : usage.iterations().orElse(List.of())) {
                    if (it.isMessage()) {
                        iterations.add(tokens(it.asMessage(), message));
                    } else if (it.isFallbackMessage()) {
                        iterations.add(tokens(it.asFallbackMessage()));
                    }
                }
            }
        } catch (AnthropicInvalidDataException e) {
            // A usage shape this SDK version cannot read must not turn a finished run into an error.
            log.warn(
                    "usage.iterations unreadable, using the top-level usage: {}",
                    e.getClass().getSimpleName());
            iterations = List.of();
        }
        if (!iterations.isEmpty()) {
            return iterations;
        }
        return List.of(new Tokens(
                message.model().asString(),
                usage.inputTokens(),
                usage.outputTokens(),
                usage.cacheCreationInputTokens().orElse(0L),
                usage.cacheReadInputTokens().orElse(0L)));
    }

    private static Tokens tokens(BetaMessageIterationUsage m, BetaMessage message) {
        return new Tokens(
                m.model().map(x -> x.asString()).orElse(message.model().asString()),
                m.inputTokens(),
                m.outputTokens(),
                m.cacheCreationInputTokens(),
                m.cacheReadInputTokens());
    }

    private static Tokens tokens(BetaFallbackMessageIterationUsage f) {
        return new Tokens(
                f.model().asString(),
                f.inputTokens(),
                f.outputTokens(),
                f.cacheCreationInputTokens(),
                f.cacheReadInputTokens());
    }

    private static Usage sum(List<Tokens> passes) {
        return new Usage(
                passes.stream().mapToLong(Tokens::input).sum(),
                passes.stream().mapToLong(Tokens::output).sum(),
                passes.stream().mapToLong(Tokens::cacheWrite).sum(),
                passes.stream().mapToLong(Tokens::cacheRead).sum());
    }

    private static final class Expired extends RuntimeException {
        Expired() {
            super(null, null, false, false);
        }
    }

    /** The response ended without message_stop (a dropped connection the SDK did not report). */
    private static final class StreamEndedEarly extends RuntimeException {
        StreamEndedEarly() {
            super(null, null, false, false);
        }
    }

    /** One streamed response: forwards trace events as blocks arrive and accumulates the final message. */
    private final class Pass {
        private final Consumer<TraceEvent> sink;
        private final long indexOffset;
        private final BetaMessageAccumulator accumulator = BetaMessageAccumulator.create();
        private final Map<Long, BetaMcpToolUseBlock> toolUses = new HashMap<>();
        private final Map<Long, StringBuilder> toolInput = new HashMap<>();
        private final Set<Long> textBlocks = new HashSet<>();
        private String model = properties.model();
        private long input;
        private long output;
        private long cacheWrite;
        private long cacheRead;
        private boolean stopped;
        private List<BetaMessageDeltaUsage.Iteration> deltaIterations = List.of();

        Pass(Consumer<TraceEvent> sink, long indexOffset) {
            this.sink = sink;
            this.indexOffset = indexOffset;
        }

        void accept(BetaRawMessageStreamEvent event) {
            accumulator.accumulate(event);
            if (event.messageStop().isPresent()) {
                stopped = true;
            }
            event.messageStart().ifPresent(start -> {
                BetaUsage u = start.message().usage();
                model = start.message().model().asString();
                input = u.inputTokens();
                output = u.outputTokens();
                cacheWrite = u.cacheCreationInputTokens().orElse(0L);
                cacheRead = u.cacheReadInputTokens().orElse(0L);
            });
            event.messageDelta().ifPresent(delta -> {
                delta.usage().iterations().ifPresent(list -> deltaIterations = list);
                output = delta.usage().outputTokens();
                delta.usage().inputTokens().ifPresent(v -> input = v);
                delta.usage().cacheCreationInputTokens().ifPresent(v -> cacheWrite = v);
                delta.usage().cacheReadInputTokens().ifPresent(v -> cacheRead = v);
            });
            event.contentBlockStart().ifPresent(this::start);
            event.contentBlockDelta().ifPresent(this::delta);
            event.contentBlockStop().ifPresent(stop -> {
                BetaMcpToolUseBlock use = toolUses.remove(stop.index());
                if (use != null) {
                    sink.accept(new TraceEvent.ToolUse(
                            use.id(), use.name(), use.serverName(), input(use, toolInput.remove(stop.index()))));
                }
            });
        }

        private void start(BetaRawContentBlockStartEvent start) {
            BetaRawContentBlockStartEvent.ContentBlock block = start.contentBlock();
            if (block.isMcpToolUse()) {
                toolUses.put(start.index(), block.asMcpToolUse());
            } else if (block.isMcpToolResult()) {
                sink.accept(result(block.asMcpToolResult()));
            } else if (block.isText()) {
                textBlocks.add(start.index());
                String text = block.asText().text();
                if (!text.isEmpty()) {
                    sink.accept(new TraceEvent.Text(indexOffset + start.index(), text));
                }
            } else if (block.isFallback()) {
                var fallback = block.asFallback();
                sink.accept(new TraceEvent.Fallback(
                        fallback.from().model().asString(),
                        fallback.to().model().asString()));
            }
        }

        private void delta(BetaRawContentBlockDeltaEvent delta) {
            long index = delta.index();
            delta.delta().inputJson().ifPresent(j -> {
                if (toolUses.containsKey(index)) {
                    toolInput.computeIfAbsent(index, k -> new StringBuilder()).append(j.partialJson());
                }
            });
            delta.delta().text().ifPresent(t -> {
                if (textBlocks.contains(index) && !t.text().isEmpty()) {
                    sink.accept(new TraceEvent.Text(indexOffset + index, t.text()));
                }
            });
        }

        /** The tool's arguments: the streamed JSON when there was any, else the input of the start block. */
        private Object input(BetaMcpToolUseBlock use, StringBuilder streamed) {
            try {
                String text = streamed != null && !streamed.isEmpty()
                        ? streamed.toString()
                        : ObjectMappers.jsonMapper().writeValueAsString(use._input());
                return json.readTree(text);
            } catch (Exception e) {
                return streamed == null ? "{}" : streamed.toString();
            }
        }

        BetaMessage message() {
            return accumulator.message();
        }

        boolean finished() {
            return stopped;
        }

        List<BetaMessageDeltaUsage.Iteration> deltaIterations() {
            return deltaIterations;
        }

        List<Tokens> tokensSoFar() {
            return input + output + cacheWrite + cacheRead == 0
                    ? List.of()
                    : List.of(new Tokens(model, input, output, cacheWrite, cacheRead));
        }
    }

    static TraceEvent.ToolResult result(BetaMcpToolResultBlock block) {
        BetaMcpToolResultBlock.Content content = block.content();
        String text = content.isString()
                ? content.asString()
                : content.betaMcpToolResultBlock().orElse(List.of()).stream()
                        .map(BetaTextBlock::text)
                        .collect(Collectors.joining("\n"));
        boolean truncated = text.length() > SUMMARY_LENGTH;
        String summary = truncated ? text.substring(0, SUMMARY_LENGTH) + "…" : text;
        return new TraceEvent.ToolResult(block.toolUseId(), block.isError(), summary, truncated);
    }
}
