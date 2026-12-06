package com.specshield.agentgate.web;

import com.specshield.agentgate.application.PeopleService;
import com.specshield.agentgate.application.TicketService;
import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.domain.Role;
import com.specshield.agentgate.domain.Technician;
import com.specshield.agentgate.domain.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The caller, the people of their company and its technicians: what screens need to show names. */
@RestController
@Tag(name = "People")
@SecurityRequirement(name = "bearer")
class PeopleController {

    private final PeopleService people;
    private final TicketService tickets;

    PeopleController(PeopleService people, TicketService tickets) {
        this.people = people;
        this.tickets = tickets;
    }

    @GetMapping(path = "/api/v1/me", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Who the caller is: name, role and company, and whether a person or an AI agent")
    MeResponse me(Actor actor) {
        PeopleService.Me me = people.me(actor);
        return new MeResponse(
                me.user().id(),
                me.user().displayName(),
                me.user().role(),
                me.tenant().id(),
                me.tenant().name(),
                actor.type(),
                actor.clientId());
    }

    @GetMapping(path = "/api/v1/people", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "The people of the caller's company: names and roles (staff, supervisors)")
    List<PersonResponse> people(Actor actor) {
        return people.people(actor).stream().map(PersonResponse::of).toList();
    }

    @GetMapping(path = "/api/v1/technicians", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "The company's technicians, with skills and region (staff, supervisors)")
    List<TechnicianResponse> technicians(Actor actor) {
        return tickets.technicians(actor).stream()
                .sorted(java.util.Comparator.comparing(Technician::name))
                .map(TechnicianResponse::of)
                .toList();
    }

    @Schema(description = "The caller. `clientId` is the OAuth client the token was issued to.")
    record MeResponse(
            UUID userId,
            String displayName,
            Role role,
            UUID tenantId,
            String tenantName,
            ActorType actorType,
            String clientId) {}

    record PersonResponse(UUID id, String displayName, Role role) {
        static PersonResponse of(User u) {
            return new PersonResponse(u.id(), u.displayName(), u.role());
        }
    }

    record TechnicianResponse(UUID id, String name, List<String> skills, String region) {
        static TechnicianResponse of(Technician t) {
            return new TechnicianResponse(
                    t.id(), t.name(), t.skills().stream().sorted().toList(), t.region());
        }
    }
}
