package com.specshield.agentgate.auth.clients;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The scopes a client can be granted, with the plain-English text the consent screen shows. There is deliberately no
 * scope to approve, close or delete: only a human supervisor in the portal decides (AGENTS.md, section 2).
 */
public final class Scopes {

    public static final String READ = "tickets:read";
    public static final String WRITE = "tickets:write";
    public static final String ASSIGN = "tickets:assign";
    public static final Set<String> ALL = Set.of(READ, WRITE, ASSIGN);

    /** In the order the consent screen lists them. */
    public static final Map<String, String> DESCRIPTIONS = descriptions();

    private Scopes() {}

    private static Map<String, String> descriptions() {
        Map<String, String> d = new LinkedHashMap<>();
        d.put(READ, "See your company's tickets, comments and technicians.");
        d.put(WRITE, "Create tickets, add comments, start work and ask a supervisor to approve completion.");
        d.put(ASSIGN, "Assign technicians to tickets.");
        return Collections.unmodifiableMap(d);
    }

    public static String describe(String scope) {
        return DESCRIPTIONS.getOrDefault(scope, scope);
    }
}
