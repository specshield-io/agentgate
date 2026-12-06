package com.specshield.agentgate.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Advice for an assignment: does the technician have the skills the ticket seems to need, and do they cover the site's
 * region? Warnings only; the assignment itself is allowed by {@link TicketPolicy} alone.
 *
 * <p>The ticket text is untrusted. It is only matched against a fixed keyword list here; nothing in it can change what
 * is checked or add a warning of its own.
 */
public final class AssignmentCheck {

    /** Keyword (whole word, lower case) to skill, in the demo data's vocabulary. */
    private static final Map<String, String> KEYWORDS = keywords();

    private static final Set<String> REGIONS = Set.of("north", "south", "east", "west");
    private static final Pattern WORD = Pattern.compile("[^a-z]+");

    public enum Kind {
        SKILL_MISMATCH,
        REGION_MISMATCH
    }

    public record Warning(Kind kind, String message) {}

    private AssignmentCheck() {}

    /** The skills the ticket's title and description point to (may be empty). */
    public static Set<String> requiredSkills(Ticket ticket) {
        Set<String> skills = new LinkedHashSet<>();
        String text = (ticket.title() + " " + (ticket.description() == null ? "" : ticket.description()))
                .toLowerCase(Locale.ROOT);
        for (String word : WORD.split(text)) {
            String skill = KEYWORDS.get(word);
            if (skill != null) {
                skills.add(skill);
            }
        }
        return skills;
    }

    /** The service region the site address names, if it names exactly one. */
    public static java.util.Optional<String> siteRegion(Ticket ticket) {
        Set<String> found = new LinkedHashSet<>();
        for (String word : WORD.split(ticket.siteAddress().toLowerCase(Locale.ROOT))) {
            if (REGIONS.contains(word)) {
                found.add(word);
            }
        }
        return found.size() == 1 ? java.util.Optional.of(found.iterator().next()) : java.util.Optional.empty();
    }

    public static List<Warning> warnings(Ticket ticket, Technician technician) {
        List<Warning> warnings = new ArrayList<>();
        Set<String> missing = new LinkedHashSet<>(requiredSkills(ticket));
        missing.removeAll(technician.skills());
        if (!missing.isEmpty()) {
            warnings.add(new Warning(
                    Kind.SKILL_MISMATCH,
                    "The ticket looks like " + String.join(", ", missing) + " work; the technician's skills are "
                            + String.join(", ", new java.util.TreeSet<>(technician.skills())) + "."));
        }
        siteRegion(ticket)
                .filter(region -> !region.equalsIgnoreCase(technician.region()))
                .ifPresent(region -> warnings.add(new Warning(
                        Kind.REGION_MISMATCH,
                        "The site is in the " + region + " region; the technician covers " + technician.region()
                                + ".")));
        return List.copyOf(warnings);
    }

    private static Map<String, String> keywords() {
        Map<String, String> k = new LinkedHashMap<>();
        for (String w : List.of(
                "heat", "heating", "furnace", "thermostat", "hvac", "ac", "air", "cooling", "vent", "venting", "fan")) {
            k.put(w, "hvac");
        }
        for (String w : List.of(
                "sink",
                "toilet",
                "faucet",
                "drain",
                "draining",
                "leak",
                "leaking",
                "pipe",
                "pump",
                "water",
                "plumbing")) {
            k.put(w, "plumbing");
        }
        for (String w : List.of(
                "breaker", "outlet", "gfci", "light", "lights", "wiring", "electrical", "detector", "flickering")) {
            k.put(w, "electrical");
        }
        for (String w :
                List.of("dishwasher", "refrigerator", "fridge", "dryer", "washer", "oven", "appliance", "appliances")) {
            k.put(w, "appliances");
        }
        return Map.copyOf(k);
    }
}
