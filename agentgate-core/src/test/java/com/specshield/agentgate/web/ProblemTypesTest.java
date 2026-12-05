package com.specshield.agentgate.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ProblemTypesTest {

    @ParameterizedTest(name = "status {0} maps to {1}")
    @CsvSource({
        "400, malformed-request",
        "401, unauthorized",
        "403, forbidden",
        "404, not-found",
        "405, method-not-allowed",
        "406, not-acceptable",
        "409, conflict",
        "415, unsupported-media-type",
        "429, too-many-requests",
        "500, internal-error",
        "503, internal-error",
        "418, http-error"
    })
    void typeForStatus(int status, String slug) {
        assertThat(ProblemTypes.forStatus(status)).isEqualTo(URI.create("urn:agentgate:problem:" + slug));
    }
}
