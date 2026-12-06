package com.specshield.agentgate.web;

import com.specshield.agentgate.application.AgentActivityService;
import com.specshield.agentgate.application.AgentCall;
import com.specshield.agentgate.application.PageResult;
import com.specshield.agentgate.domain.Actor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** The tenant's log of AI agent tool calls ({@code agent_audit}), newest first (supervisors). Read only. */
@RestController
@RequestMapping(path = "/api/v1/agent-activity", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Audit")
@SecurityRequirement(name = "bearer")
class AgentActivityController {

    private static final TypeReference<Map<String, Object>> OBJECT = new TypeReference<>() {};

    private final AgentActivityService activity;
    private final JsonMapper json;

    AgentActivityController(AgentActivityService activity, JsonMapper json) {
        this.activity = activity;
        this.json = json;
    }

    @GetMapping
    @Operation(
            summary = "AI agent tool calls, newest first (supervisors)",
            description = "One row per MCP tool call. Arguments only as a SHA-256 and a redacted copy (free text as its"
                    + " length). `size` above 50 is treated as 50.")
    AgentCallPageResponse search(
            Actor actor,
            @RequestParam(required = false) String clientId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PageResult<AgentCall> result = activity.search(actor, clientId, Pages.of(page, size));
        return new AgentCallPageResponse(
                result.items().stream().map(this::response).toList(),
                result.page(),
                result.size(),
                result.totalItems(),
                result.totalPages());
    }

    private AgentCallResponse response(AgentCall c) {
        return new AgentCallResponse(
                c.at(),
                c.clientId(),
                c.subject(),
                c.tool(),
                c.argsSha256(),
                json.readValue(c.argsRedactedJson(), OBJECT),
                c.resultStatus(),
                c.latencyMs(),
                c.correlationId());
    }

    @Schema(
            description =
                    "One agent tool call. `subject` is the user the agent acted for; `resultStatus` is `ok` or the"
                            + " error kind.")
    record AgentCallResponse(
            Instant at,
            String clientId,
            UUID subject,
            String tool,
            String argsSha256,
            Map<String, Object> argsRedacted,
            String resultStatus,
            long latencyMs,
            String correlationId) {}

    record AgentCallPageResponse(List<AgentCallResponse> items, int page, int size, long totalItems, long totalPages) {}
}
