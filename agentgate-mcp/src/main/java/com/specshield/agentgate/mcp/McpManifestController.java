package com.specshield.agentgate.mcp;

import io.modelcontextprotocol.server.McpStatelessServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /mcp-manifest}: the SHA-256 of every tool this server offers, public, so an MCP client can pin them and
 * notice when a tool's name, description or schema changes after it was approved (rug-pull protection). The client
 * hashes the tools from {@code tools/list} the same way ({@link ToolManifest#CANONICAL_FORM}) and compares.
 * {@code matches_lock} says whether the running tools are the ones pinned in the build's {@code tool-manifest.lock}.
 */
@RestController
@Tag(name = "MCP")
public class McpManifestController {

    public static final String PATH = "/mcp-manifest";

    private final Map<String, Object> manifest;

    public McpManifestController(
            @Qualifier("agentGateTools") List<McpStatelessServerFeatures.SyncToolSpecification> tools,
            @Value("${spring.ai.mcp.server.name:agentgate}") String serverName,
            @Value("${spring.ai.mcp.server.version:unknown}") String serverVersion) {
        List<McpSchema.Tool> defined = tools.stream()
                .map(McpStatelessServerFeatures.SyncToolSpecification::tool)
                .toList();
        String sha256 = ToolManifest.sha256(defined);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("server", Map.of("name", serverName, "version", serverVersion));
        body.put("algorithm", "SHA-256");
        body.put("canonical_form", ToolManifest.CANONICAL_FORM);
        body.put("manifest_sha256", sha256);
        body.put("matches_lock", sha256.equals(ToolManifest.lockedSha256()));
        body.put(
                "tools",
                defined.stream()
                        .sorted(java.util.Comparator.comparing(McpSchema.Tool::name))
                        .map(t -> Map.of("name", t.name(), "sha256", ToolManifest.toolSha256(t)))
                        .toList());
        this.manifest = Map.copyOf(body);
    }

    @GetMapping(path = PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "SHA-256 of every MCP tool, to pin them (rug-pull protection)",
            description = "Public. No authentication needed. Recompute the hashes from tools/list as canonical_form"
                    + " describes and compare.")
    ResponseEntity<Map<String, Object>> manifest() {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(new LinkedHashMap<>(orderedManifest()));
    }

    private Map<String, Object> orderedManifest() {
        Map<String, Object> ordered = new LinkedHashMap<>();
        for (String key :
                List.of("server", "algorithm", "canonical_form", "manifest_sha256", "matches_lock", "tools")) {
            ordered.put(key, manifest.get(key));
        }
        return ordered;
    }
}
