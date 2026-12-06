package com.specshield.agentgate.web;

import com.specshield.agentgate.application.AgentAccess;
import com.specshield.agentgate.application.AgentAccessService;
import com.specshield.agentgate.domain.Actor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The agent kill switch of the caller's tenant. Supervisors read it; only a human supervisor (the portal) changes it.
 * While it is off, every MCP tool call answers {@code disabled}.
 */
@RestController
@RequestMapping(path = "/api/v1/settings/agent-access", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Settings")
@SecurityRequirement(name = "bearer")
class AgentAccessController {

    private final AgentAccessService access;

    AgentAccessController(AgentAccessService access) {
        this.access = access;
    }

    @GetMapping
    @Operation(summary = "Whether AI agents may act for this company (supervisors)")
    AgentAccessResponse getAgentAccess(Actor actor) {
        return AgentAccessResponse.of(access.get(actor));
    }

    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Switch AI agent access on or off (human supervisors); takes effect within one second")
    AgentAccessResponse changeAgentAccess(Actor actor, @Valid @RequestBody AgentAccessRequest body) {
        return AgentAccessResponse.of(access.change(actor, body.enabled()));
    }

    record AgentAccessRequest(@NotNull Boolean enabled) {}

    record AgentAccessResponse(
            boolean enabled,
            @Schema(nullable = true) Instant updatedAt,
            @Schema(nullable = true) UUID updatedBy) {
        static AgentAccessResponse of(AgentAccess a) {
            return new AgentAccessResponse(a.enabled(), a.updatedAt(), a.updatedBy());
        }
    }
}
