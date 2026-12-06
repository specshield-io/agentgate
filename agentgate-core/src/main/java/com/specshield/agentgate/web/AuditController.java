package com.specshield.agentgate.web;

import com.specshield.agentgate.application.AuditService;
import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.domain.AuditEvent;
import com.specshield.agentgate.web.ApiDtos.AuditPageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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

    @GetMapping(path = "/export.csv", produces = "text/csv")
    @Operation(
            summary = "Export the audit trail as CSV",
            description =
                    "Supervisors. Same filters as search, the newest 10,000 events at most, newest first. RFC 4180;"
                            + " cells that a spreadsheet would run as a formula start with a single quote.")
    ResponseEntity<byte[]> export(
            Actor actor,
            @RequestParam(required = false) UUID ticketId,
            @RequestParam(required = false) ActorType actorType) {
        StringBuilder csv = new StringBuilder(Csv.row(HEADER));
        audit.export(actor, ticketId, actorType).forEach(e -> csv.append(Csv.row(cells(e))));
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"audit.csv\"")
                .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    static final List<String> HEADER = List.of(
            "at",
            "action",
            "actor_type",
            "actor_user_id",
            "actor_client_id",
            "ticket_id",
            "before",
            "after",
            "correlation_id");

    static List<String> cells(AuditEvent e) {
        return java.util.Arrays.asList(
                e.at().toString(),
                e.action().name(),
                e.actor().type().name(),
                e.actor().userId().toString(),
                e.actor().clientId(),
                e.ticketId().toString(),
                e.before(),
                e.after(),
                e.correlationId());
    }
}
