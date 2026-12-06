package com.specshield.agentgate.web;

import com.specshield.agentgate.application.TicketFilter;
import com.specshield.agentgate.application.TicketService;
import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.NewTicket;
import com.specshield.agentgate.domain.Priority;
import com.specshield.agentgate.domain.Ticket;
import com.specshield.agentgate.domain.TicketStatus;
import com.specshield.agentgate.web.ApiDtos.ApprovalResponse;
import com.specshield.agentgate.web.ApiDtos.AssignRequest;
import com.specshield.agentgate.web.ApiDtos.CancelRequest;
import com.specshield.agentgate.web.ApiDtos.CommentRequest;
import com.specshield.agentgate.web.ApiDtos.CommentResponse;
import com.specshield.agentgate.web.ApiDtos.CreateTicketRequest;
import com.specshield.agentgate.web.ApiDtos.RequestCompletionRequest;
import com.specshield.agentgate.web.ApiDtos.StatusChangeResponse;
import com.specshield.agentgate.web.ApiDtos.TicketPageResponse;
import com.specshield.agentgate.web.ApiDtos.TicketResponse;
import com.specshield.agentgate.web.ApiDtos.VersionRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tickets. Access follows {@code TicketPolicy}: requesters see and raise their own tickets; staff and supervisors work
 * every ticket of their tenant. A ticket of another tenant, or one the caller may not see, is 404.
 */
@RestController
@RequestMapping(path = "/api/v1/tickets", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Tickets")
@SecurityRequirement(name = "bearer")
class TicketController {

    static final String IDEMPOTENCY_KEY_DESCRIPTION =
            "Optional. Repeating a request with the same key (8-128 characters of A-Z a-z 0-9 _ -) within 24 hours"
                    + " returns the first response instead of creating again.";

    private final TicketService tickets;

    TicketController(TicketService tickets) {
        this.tickets = tickets;
    }

    @GetMapping
    @Operation(summary = "Search tickets", description = "Newest first. `size` above 50 is treated as 50.")
    TicketPageResponse search(
            Actor actor,
            @RequestParam(required = false) TicketStatus status,
            @RequestParam(required = false) Priority priority,
            @Parameter(description = "Full-text search over title and description (web-search syntax)")
                    @RequestParam(required = false)
                    String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return TicketPageResponse.of(
                tickets.search(actor, new TicketFilter(status, priority, q), Pages.of(page, size)));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Raise a ticket")
    @ApiResponse(responseCode = "201", description = "Created", useReturnTypeSchema = true)
    @Parameter(
            in = ParameterIn.HEADER,
            name = IdempotencyFilter.HEADER,
            description = IDEMPOTENCY_KEY_DESCRIPTION,
            schema = @io.swagger.v3.oas.annotations.media.Schema(type = "string"))
    ResponseEntity<TicketResponse> create(Actor actor, @Valid @RequestBody CreateTicketRequest body) {
        Ticket ticket = tickets.create(
                actor, new NewTicket(body.title(), body.description(), body.priority(), body.siteAddress()));
        return ResponseEntity.created(URI.create("/api/v1/tickets/" + ticket.id()))
                .body(TicketResponse.of(ticket));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a ticket")
    TicketResponse get(Actor actor, @PathVariable UUID id) {
        return TicketResponse.of(tickets.get(actor, id));
    }

    @GetMapping(path = "/export.csv", produces = "text/csv")
    @Operation(
            summary = "Export tickets as CSV",
            description = "Staff and supervisors. Same filters as search, every match (up to 10,000), newest first."
                    + " RFC 4180; cells that a spreadsheet would run as a formula start with a single quote.")
    ResponseEntity<byte[]> export(
            Actor actor,
            @RequestParam(required = false) TicketStatus status,
            @RequestParam(required = false) Priority priority,
            @RequestParam(required = false) String q) {
        List<Ticket> rows = tickets.export(actor, new TicketFilter(status, priority, q));
        StringBuilder csv = new StringBuilder(Csv.row(TicketCsv.HEADER));
        rows.forEach(t -> csv.append(Csv.row(TicketCsv.cells(t))));
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"tickets.csv\"")
                .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    @PostMapping(path = "/{id}/assign", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Assign a technician (staff, supervisors)")
    TicketResponse assign(Actor actor, @PathVariable UUID id, @Valid @RequestBody AssignRequest body) {
        return TicketResponse.of(tickets.assign(actor, id, body.technicianId(), body.version()));
    }

    @PostMapping("/{id}/start")
    @Operation(summary = "Start work (staff, supervisors)")
    TicketResponse start(
            Actor actor, @PathVariable UUID id, @Valid @RequestBody(required = false) VersionRequest body) {
        return TicketResponse.of(tickets.start(actor, id, body == null ? null : body.version()));
    }

    @PostMapping(path = "/{id}/request-completion", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Ask a supervisor to approve completion",
            description = "Creates a PENDING approval. The ticket closes only when a human supervisor approves.")
    ApprovalResponse requestCompletion(
            Actor actor, @PathVariable UUID id, @Valid @RequestBody RequestCompletionRequest body) {
        return ApprovalResponse.of(tickets.requestCompletion(actor, id, body.note(), body.version()));
    }

    @PostMapping(path = "/{id}/cancel", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Cancel a NEW or ASSIGNED ticket (its requester or a supervisor; people only)")
    TicketResponse cancel(Actor actor, @PathVariable UUID id, @Valid @RequestBody CancelRequest body) {
        return TicketResponse.of(tickets.cancel(actor, id, body.reason(), body.version()));
    }

    @GetMapping("/{id}/history")
    @Operation(
            summary = "A ticket's status history, oldest first",
            description = "Whoever may see the ticket. Each step says whether a person or an AI agent took it; no user"
                    + " ids, no ticket text.")
    List<StatusChangeResponse> history(Actor actor, @PathVariable UUID id) {
        return tickets.history(actor, id).stream().map(StatusChangeResponse::of).toList();
    }

    @GetMapping("/{id}/comments")
    @Operation(summary = "List a ticket's comments, oldest first")
    List<CommentResponse> comments(Actor actor, @PathVariable UUID id) {
        return tickets.comments(actor, id).stream().map(CommentResponse::of).toList();
    }

    @PostMapping(path = "/{id}/comments", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Comment on a ticket")
    @ApiResponse(responseCode = "201", description = "Created", useReturnTypeSchema = true)
    @Parameter(
            in = ParameterIn.HEADER,
            name = IdempotencyFilter.HEADER,
            description = IDEMPOTENCY_KEY_DESCRIPTION,
            schema = @io.swagger.v3.oas.annotations.media.Schema(type = "string"))
    ResponseEntity<CommentResponse> comment(
            Actor actor, @PathVariable UUID id, @Valid @RequestBody CommentRequest body) {
        CommentResponse comment = CommentResponse.of(tickets.comment(actor, id, body.body()));
        return ResponseEntity.created(URI.create("/api/v1/tickets/" + id + "/comments"))
                .body(comment);
    }
}
