package com.specshield.agentgate.web;

import com.specshield.agentgate.application.AuditService;
import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.web.ApiDtos.AuditPageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The tenant's audit trail, newest first (supervisors). Read only. */
@RestController
@RequestMapping(path = "/api/v1/audit", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Audit")
@SecurityRequirement(name = "bearer")
class AuditController {

    private final AuditService audit;

    AuditController(AuditService audit) {
        this.audit = audit;
    }

    @GetMapping
    @Operation(summary = "Search the audit trail", description = "`size` above 50 is treated as 50.")
    AuditPageResponse search(
            Actor actor,
            @RequestParam(required = false) UUID ticketId,
            @RequestParam(required = false) ActorType actorType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return AuditPageResponse.of(audit.search(actor, ticketId, actorType, Pages.of(page, size)));
    }
}
