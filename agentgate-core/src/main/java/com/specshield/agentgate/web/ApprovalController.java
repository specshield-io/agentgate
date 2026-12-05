package com.specshield.agentgate.web;

import com.specshield.agentgate.application.ApprovalService;
import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.ApprovalDecision;
import com.specshield.agentgate.web.ApiDtos.ApprovalResponse;
import com.specshield.agentgate.web.ApiDtos.RejectRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Completion approvals: human supervisors only. An agent token is refused (403) whatever its role or scopes; approving
 * is the only way a ticket closes.
 */
@RestController
@RequestMapping(path = "/api/v1/approvals", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Approvals")
@SecurityRequirement(name = "bearer")
class ApprovalController {

    private final ApprovalService approvals;

    ApprovalController(ApprovalService approvals) {
        this.approvals = approvals;
    }

    @GetMapping
    @Operation(summary = "List approvals by decision (default PENDING), oldest request first")
    List<ApprovalResponse> list(Actor actor, @RequestParam(defaultValue = "PENDING") ApprovalDecision status) {
        return approvals.list(actor, status).stream().map(ApprovalResponse::of).toList();
    }

    @PostMapping("/{id}/approve")
    @Operation(summary = "Approve completion; the ticket closes")
    ApprovalResponse approve(Actor actor, @PathVariable UUID id) {
        return ApprovalResponse.of(approvals.approve(actor, id));
    }

    @PostMapping(path = "/{id}/reject", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Reject completion with a reason; the ticket goes back to IN_PROGRESS")
    ApprovalResponse reject(Actor actor, @PathVariable UUID id, @Valid @RequestBody RejectRequest body) {
        return ApprovalResponse.of(approvals.reject(actor, id, body.reason()));
    }
}
