package com.specshield.agentgate.web;

import com.specshield.agentgate.application.ServiceInfo;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "What is running: service name, version and git commit; when the demo data resets.")
public record MetaResponse(
        @Schema(example = "agentgate") String name,
        @Schema(example = "0.1.0-SNAPSHOT") String version,
        @Schema(example = "1a2b3c4") String gitSha,

        @Schema(nullable = true, example = "03:00 UTC", description = "When the synthetic demo data resets each night")
        String dataResetsAt) {

    static MetaResponse of(ServiceInfo info, String dataResetsAt) {
        return new MetaResponse(info.name(), info.version(), info.gitSha(), dataResetsAt);
    }
}
