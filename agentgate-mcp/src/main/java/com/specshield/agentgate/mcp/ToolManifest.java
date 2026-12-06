package com.specshield.agentgate.mcp;

import io.modelcontextprotocol.spec.McpSchema;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pins the tool surface agents see (rug-pull protection): the SHA-256 of the canonical JSON of every tool's name,
 * description, input schema and output schema, sorted by name, object keys sorted, nulls dropped, no whitespace. The
 * expected value is in {@code tool-manifest.lock}; tests fail when the tools change and the lock does not. The same
 * hashes are published at {@code /mcp-manifest}.
 */
public final class ToolManifest {

    public static final String LOCK_RESOURCE = "tool-manifest.lock";

    /** How a client reproduces the hashes (also published at {@code /mcp-manifest}). */
    public static final String CANONICAL_FORM = "JSON of {name, description, inputSchema, outputSchema} per tool,"
            + " object keys sorted, null values dropped, no whitespace, UTF-8; manifest_sha256 covers the JSON array"
            + " of all tools sorted by name";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ToolManifest() {}

    /** The canonical JSON of the tools, as {@code tools/list} returns them. */
    public static String canonicalJson(List<McpSchema.Tool> tools) {
        List<Object> entries = new ArrayList<>();
        tools.stream().sorted(Comparator.comparing(McpSchema.Tool::name)).forEach(tool -> entries.add(entry(tool)));
        return JSON.writeValueAsString(entries);
    }

    /** SHA-256 (hex) of the canonical JSON of all tools: the value in the lock. */
    public static String sha256(List<McpSchema.Tool> tools) {
        return hex(canonicalJson(tools));
    }

    /** SHA-256 (hex) of one tool's canonical JSON. */
    public static String toolSha256(McpSchema.Tool tool) {
        return hex(JSON.writeValueAsString(entry(tool)));
    }

    /** The {@code sha256=} value of the lock on the class path. */
    public static String lockedSha256() {
        return AgentResources.classpath(LOCK_RESOURCE)
                .lines()
                .filter(line -> line.startsWith("sha256="))
                .map(line -> line.substring("sha256=".length()).strip())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(LOCK_RESOURCE + " has no sha256= line"));
    }

    /** The lock file's content for these tools: the manifest hash, then one line per tool so diffs show which. */
    public static String lockFile(List<McpSchema.Tool> tools) {
        StringBuilder text = new StringBuilder();
        text.append("# AgentGate MCP tool manifest lock. Generated; do not edit by hand.\n");
        text.append(
                "# SHA-256 of the canonical JSON of each tool's name, description, inputSchema and outputSchema.\n");
        text.append(
                "# Regenerate after an intended tool change (AGENTS.md, section 5) and commit it in the same PR.\n");
        text.append("sha256=").append(sha256(tools)).append('\n');
        tools.stream()
                .sorted(Comparator.comparing(McpSchema.Tool::name))
                .forEach(tool -> text.append("tool=")
                        .append(tool.name())
                        .append(" sha256=")
                        .append(toolSha256(tool))
                        .append('\n'));
        return text.toString();
    }

    private static Object entry(McpSchema.Tool tool) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("name", tool.name());
        entry.put("description", tool.description());
        entry.put("inputSchema", JSON.convertValue(tool.inputSchema(), new TypeReference<Map<String, Object>>() {}));
        entry.put("outputSchema", tool.outputSchema());
        return canonical(entry);
    }

    private static String hex(String canonical) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Maps with sorted keys and without null values, recursively. */
    static Object canonical(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new TreeMap<>();
            map.forEach((k, v) -> {
                if (v != null) {
                    sorted.put(String.valueOf(k), canonical(v));
                }
            });
            return sorted;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(ToolManifest::canonical).toList();
        }
        return value;
    }
}
