package com.specshield.agentgate.playground;

import static org.assertj.core.api.Assertions.assertThat;

import com.anthropic.core.JsonValue;
import com.anthropic.core.http.Headers;
import com.anthropic.errors.BadRequestException;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What the log says about an Anthropic API error: enough to diagnose, nothing secret, no public URL. */
class AnthropicErrorLogTest {

    static BadRequestException badRequest(String message) {
        return BadRequestException.builder()
                .headers(Headers.builder().put("request-id", "req_test_1").build())
                .body(JsonValue.from(
                        Map.of("type", "error", "error", Map.of("type", "invalid_request_error", "message", message))))
                .build();
    }

    @Test
    @DisplayName("an API error is logged with its type, request id and message")
    void typeRequestIdAndMessage() {
        String logged = PlaygroundAgent.describe(badRequest("Your credit balance is too low to access the API."));
        assertThat(logged)
                .contains("type=invalid_request_error")
                .contains("request_id=req_test_1")
                .contains("message=\"Your credit balance is too low to access the API.\"");
    }

    @Test
    @DisplayName("URLs in the message are replaced and long messages are cut")
    void urlsRedactedAndLengthCapped() {
        String logged = PlaygroundAgent.describe(
                badRequest("Connection to MCP server failed: https://abc-def.trycloudflare.com/mcp timed out"));
        assertThat(logged).contains("server failed: <url> timed out").doesNotContain("trycloudflare");

        String longMessage = "x".repeat(PlaygroundAgent.MAX_LOGGED_MESSAGE + 50);
        assertThat(PlaygroundAgent.describe(badRequest(longMessage)))
                .contains("x".repeat(PlaygroundAgent.MAX_LOGGED_MESSAGE) + "...\"")
                .doesNotContain("x".repeat(PlaygroundAgent.MAX_LOGGED_MESSAGE + 1));
    }

    @Test
    @DisplayName("an error without a body still logs something useful")
    void withoutBody() {
        BadRequestException bare = BadRequestException.builder()
                .headers(Headers.builder().build())
                .body(JsonValue.from(Map.of()))
                .build();
        assertThat(PlaygroundAgent.describe(bare)).isEqualTo("type=unknown request_id=none message=\"\"");
    }
}
