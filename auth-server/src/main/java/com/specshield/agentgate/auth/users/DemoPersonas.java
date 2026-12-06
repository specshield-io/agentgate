package com.specshield.agentgate.auth.users;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The six demo users: requester, staff and supervisor in each of the two demo tenants. Synthetic people only.
 *
 * <p>The ids are the ones agentgate-core seeds ({@code DemoData}, name-based UUIDs); both modules pin these literal
 * values in tests, so a change on one side fails the build.
 */
public final class DemoPersonas {

    public static final UUID CEDAR = UUID.fromString("1e029237-1173-301e-bf5a-f725ba86a08a");
    public static final UUID BLUEWATER = UUID.fromString("06d202f0-6360-33a6-96cc-c951d3594cb2");

    /** The public playground's tenant (agentgate-core {@code DemoData.TENANT_DEMO_PUBLIC}). It has no sign-in persona. */
    public static final UUID DEMO_PUBLIC = UUID.fromString("28f7ab9d-f3f8-34c1-bf85-9c079c80df82");

    /** The staff user of demo-public that playground tokens act for ({@code DemoData.staff(TENANT_DEMO_PUBLIC)}). */
    public static final UUID DEMO_PUBLIC_OPERATOR = UUID.fromString("219d4042-b699-3b0c-babb-9694b1c4c78b");

    public record Persona(
            String username, String displayName, String role, UUID tenantId, String tenantName, UUID userId) {}

    public static final List<Persona> ALL = List.of(
            new Persona(
                    "cedar.requester",
                    "Riley Requester",
                    "REQUESTER",
                    CEDAR,
                    "Cedar Ridge Home Services",
                    UUID.fromString("7c71f7c7-faca-38be-849b-dcf0d68fcb10")),
            new Persona(
                    "cedar.staff",
                    "Sam Staff",
                    "STAFF",
                    CEDAR,
                    "Cedar Ridge Home Services",
                    UUID.fromString("f968d35b-b77c-3bf3-b6f7-91cb718d8de3")),
            new Persona(
                    "cedar.supervisor",
                    "Pat Supervisor",
                    "SUPERVISOR",
                    CEDAR,
                    "Cedar Ridge Home Services",
                    UUID.fromString("ab633521-e552-38ab-a75d-33ca75221b67")),
            new Persona(
                    "bluewater.requester",
                    "Riley Requester",
                    "REQUESTER",
                    BLUEWATER,
                    "Bluewater Facility Care",
                    UUID.fromString("12773d97-6873-316f-9761-050d300680dc")),
            new Persona(
                    "bluewater.staff",
                    "Sam Staff",
                    "STAFF",
                    BLUEWATER,
                    "Bluewater Facility Care",
                    UUID.fromString("763ccdae-bb46-394a-ab3c-3679477ffa74")),
            new Persona(
                    "bluewater.supervisor",
                    "Pat Supervisor",
                    "SUPERVISOR",
                    BLUEWATER,
                    "Bluewater Facility Care",
                    UUID.fromString("ef33e0d7-82e1-3edb-b4a2-fa8342554cd9")));

    private DemoPersonas() {}

    public static Optional<Persona> byUsername(String username) {
        return ALL.stream().filter(p -> p.username().equals(username)).findFirst();
    }
}
