package com.specshield.agentgate.application;

import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Service;

/** Reports the running version (from META-INF/build-info.properties) and git commit (set by the image build). */
@Service
public class MetaService {

    static final String NAME = "agentgate";
    static final String UNKNOWN = "unknown";

    private final ServiceInfo info;

    /** When the demo data resets, as the banner shows it; empty when the nightly reset is off. */
    private final Optional<String> dataResetsAt;

    public MetaService(
            Optional<BuildProperties> build,
            @Value("${agentgate.git-sha:" + UNKNOWN + "}") String gitSha,
            @Value("${agentgate.demo.nightly-reset:false}") boolean nightlyReset) {
        this.dataResetsAt = nightlyReset ? Optional.of(RESET_TIME) : Optional.empty();
        String version = build.map(BuildProperties::getVersion).orElse(UNKNOWN);
        this.info = new ServiceInfo(NAME, version, gitSha == null || gitSha.isBlank() ? UNKNOWN : gitSha);
    }

    /** Must match the cron of the reset job (config.SchedulingConfig). */
    public static final String RESET_TIME = "03:00 UTC";

    public Optional<String> dataResetsAt() {
        return dataResetsAt;
    }

    public ServiceInfo info() {
        return info;
    }
}
