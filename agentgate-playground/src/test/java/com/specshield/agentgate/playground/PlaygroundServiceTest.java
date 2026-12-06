package com.specshield.agentgate.playground;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.web.ErrorResponseException;
import tools.jackson.databind.json.JsonMapper;

/** The gates in order and the visitor-facing deadline, with the agent on a stubbed API and the rest mocked. */
class PlaygroundServiceTest {

    @RegisterExtension
    static WireMockExtension api = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    final SpendLedger ledger = mock(SpendLedger.class);
    final TurnstileVerifier turnstile = mock(TurnstileVerifier.class);
    final VisitorLimiter limiter = mock(VisitorLimiter.class);
    final McpTokens tokens = mock(McpTokens.class);
    AnthropicClient client;
    PlaygroundAgent agent;

    @BeforeEach
    void setUp() {
        client = AnthropicOkHttpClient.builder()
                .apiKey("test-only-key")
                .baseUrl(api.baseUrl())
                .maxRetries(0)
                .build();
        agent = new PlaygroundAgent(
                client,
                Fixtures.properties(),
                new Pricing(Map.of("claude-opus-5-5", PricingTest.price("4", "20", "5", "0.2"))),
                JsonMapper.builder().build());
        when(ledger.spentToday()).thenReturn(BigDecimal.ZERO);
        when(ledger.secondsUntilReset()).thenReturn(3600L);
        when(turnstile.verify(any(), anyString())).thenReturn(TurnstileVerifier.Outcome.PASSED);
        when(limiter.tryRun(anyString())).thenReturn(OptionalLong.empty());
        when(tokens.mint()).thenReturn("minted");
    }

    @AfterEach
    void tearDown() {
        client.close();
    }

    PlaygroundService service(PlaygroundProperties properties, PlaygroundAgent agent) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        if (agent != null) {
            beans.addBean("agent", agent);
        }
        return new PlaygroundService(
                properties, beans.getBeanProvider(PlaygroundAgent.class), ledger, turnstile, limiter, tokens);
    }

    @Test
    @DisplayName("each gate refuses with its own status and type, in order, before anything is spent")
    void gates() {
        PlaygroundService service = service(Fixtures.properties(), agent);
        assertThat(status(() -> service(Fixtures.properties(), null).admit(1, null, "t", "ip")))
                .isEqualTo("503 service-unavailable");
        assertThat(status(() -> service.admit(null, null, "t", "ip"))).isEqualTo("400 validation-error");

        when(ledger.spentToday()).thenReturn(new BigDecimal("1.00"));
        assertThat(service.resting()).isTrue();
        assertThat(status(() -> service.admit(1, null, "t", "ip"))).isEqualTo("429 playground-resting");
        when(ledger.spentToday()).thenReturn(BigDecimal.ZERO);

        when(turnstile.verify(any(), anyString())).thenReturn(TurnstileVerifier.Outcome.FAILED);
        assertThat(status(() -> service.admit(1, null, "t", "ip"))).isEqualTo("400 verification-failed");
        when(turnstile.verify(any(), anyString())).thenReturn(TurnstileVerifier.Outcome.UNAVAILABLE);
        assertThat(status(() -> service.admit(1, null, "t", "ip"))).isEqualTo("503 service-unavailable");
        when(turnstile.verify(any(), anyString())).thenReturn(TurnstileVerifier.Outcome.PASSED);

        when(limiter.tryRun(anyString())).thenReturn(OptionalLong.of(120));
        assertThat(status(() -> service.admit(1, null, "t", "ip"))).isEqualTo("429 too-many-requests");
        when(limiter.tryRun(anyString())).thenReturn(OptionalLong.empty());

        when(tokens.mint()).thenThrow(new IllegalStateException("token request failed"));
        assertThat(status(() -> service.admit(1, null, "t", "ip"))).isEqualTo("503 service-unavailable");
    }

    @Test
    @DisplayName("one slot (fixtures): a second run while one is admitted is 429 busy; the slot returns after the run")
    void slots() {
        api.stubFor(post(urlEqualTo("/v1/messages"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "text/event-stream")
                        .withBody(Streams.message("claude-opus-5-5", 10)
                                .text("ok")
                                .end("end_turn", 1))));
        PlaygroundService service = service(Fixtures.properties(), agent);
        PlaygroundService.Admitted first = service.admit(2, null, "t", "ip");
        assertThat(status(() -> service.admit(2, null, "t", "ip"))).isEqualTo("429 too-many-requests");
        List<TraceEvent> trace = new CopyOnWriteArrayList<>();
        service.run(first, trace::add);
        assertThat(trace).extracting(TraceEvent::event).containsExactly("run", "text", "done");
        verify(ledger).record(new BigDecimal("0.000060"));
        assertThat(service.admit(2, null, "t", "ip")).isNotNull();
    }

    @Test
    @DisplayName("past the deadline the visitor gets the timeout and done at once; the call's cost is booked later")
    void deadline() {
        api.stubFor(post(urlEqualTo("/v1/messages"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "text/event-stream")
                        .withBody(Streams.message("claude-opus-5-5", 10)
                                .text("late")
                                .end("end_turn", 1))
                        .withFixedDelay(1_500)));
        PlaygroundProperties p = Fixtures.properties();
        PlaygroundProperties fast = new PlaygroundProperties(
                p.enabled(),
                p.model(),
                p.apiKey(),
                p.baseUrl(),
                p.maxTokens(),
                Duration.ofMillis(300),
                p.maxRetries(),
                p.mcpUrl(),
                p.token(),
                p.turnstile(),
                p.limits(),
                p.dailyBudgetUsd(),
                p.recordedRunUrl(),
                p.prices());
        PlaygroundService service = service(fast, agent);
        List<TraceEvent> trace = new CopyOnWriteArrayList<>();
        long started = System.nanoTime();
        service.run(service.admit(3, null, "t", "ip"), trace::add);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(1_200));
        assertThat(trace).extracting(TraceEvent::event).containsExactly("run", "error", "done");
        assertThat(((TraceEvent.Done) trace.getLast()).usage()).isNull();
        // The call itself finishes in the background; nothing more reaches the visitor, its cost is still booked.
        verify(ledger, timeout(5_000)).record(any());
        assertThat(trace).hasSize(3);
    }

    private static String status(Runnable call) {
        try {
            call.run();
        } catch (ErrorResponseException e) {
            String type = String.valueOf(e.getBody().getType());
            return e.getStatusCode().value() + " " + type.substring(type.lastIndexOf(':') + 1);
        }
        throw new AssertionError("no refusal");
    }

    @Test
    @DisplayName("the gate passes events until done and never sends two endings")
    void gateSendsOneEnding() {
        List<TraceEvent> trace = new CopyOnWriteArrayList<>();
        PlaygroundService.Gate gate = new PlaygroundService.Gate(trace::add);
        gate.accept(new TraceEvent.Text(0, "a"));
        gate.accept(new TraceEvent.Done("end_turn", "m", null, "0", true));
        gate.timeOut("m");
        gate.accept(new TraceEvent.Text(0, "late"));
        assertThat(trace).extracting(TraceEvent::event).containsExactly("text", "done");
        assertThatThrownBy(() -> status(() -> {})).isInstanceOf(AssertionError.class);
    }
}
