package com.specshield.agentgate.web;

import com.specshield.agentgate.application.MetaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Meta")
@RestController
@RequestMapping("/api/v1/meta")
public class MetaController {

    private final MetaService meta;

    public MetaController(MetaService meta) {
        this.meta = meta;
    }

    @Operation(summary = "Service name, version and git commit", description = "Public. No authentication needed.")
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    MetaResponse meta() {
        return MetaResponse.of(meta.info(), meta.dataResetsAt().orElse(null));
    }
}
