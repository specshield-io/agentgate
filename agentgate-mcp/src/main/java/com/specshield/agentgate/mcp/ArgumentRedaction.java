package com.specshield.agentgate.mcp;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the agent audit keeps of a tool call's arguments: a SHA-256 of their canonical JSON (to match identical calls)
 * and a redacted copy. Free text becomes its length, the idempotency key a marker, unknown arguments a marker; only
 * short identifiers, enums, numbers and booleans are kept. No user text or secret reaches {@code agent_audit}.
 */
final class ArgumentRedaction {

    static final Set<String> FREE_TEXT =
            Set.of("title", "description", "site_address", "body", "completion_note", "query");
    static final Set<String> IDENTIFIERS = Set.of("ticket_number", "technician_id", "status", "priority", "limit");
    static final String SECRET = "[redacted]";

    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Pattern SAFE_KEY = Pattern.compile("[a-z_]{1,40}");
    private static final int MAX_KEYS = 20;

    private ArgumentRedaction() {}

    static Map<String, Object> redact(Map<String, Object> arguments) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (arguments == null) {
            return out;
        }
        new TreeMap<>(arguments).forEach((key, value) -> {
            if (out.size() >= MAX_KEYS) {
                return;
            }
            String name = SAFE_KEY.matcher(key).matches() ? key : "[unknown argument]";
            out.put(name, redactValue(key, value));
        });
        if (arguments.size() > MAX_KEYS) {
            out.put("[more arguments]", arguments.size() - MAX_KEYS);
        }
        return out;
    }

    private static Object redactValue(String key, Object value) {
        if (value == null) {
            return null;
        }
        if (FREE_TEXT.contains(key)) {
            return value instanceof String s ? "[text: " + s.length() + " chars]" : SECRET;
        }
        if (IDENTIFIERS.contains(key)) {
            if (value instanceof Number || value instanceof Boolean) {
                return value;
            }
            if (value instanceof String s && SAFE.matcher(s).matches()) {
                return s;
            }
        }
        return SECRET;
    }

    static String sha256(Map<String, Object> arguments, JsonMapper json) {
        try {
            byte[] canonical = json.writeValueAsString(ToolManifest.canonical(arguments == null ? Map.of() : arguments))
                    .getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
