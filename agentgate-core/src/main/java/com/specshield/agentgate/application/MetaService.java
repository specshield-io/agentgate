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

    public MetaService(Optional<BuildProperties> build, @Value("${agentgate.git-sha:" + UNKNOWN + "}") String gitSha) {
        String version = build.map(BuildProperties::getVersion).orElse(UNKNOWN);
        this.info = new ServiceInfo(NAME, version, gitSha == null || gitSha.isBlank() ? UNKNOWN : gitSha);
    }

    public ServiceInfo info() {
        return info;
    }
}
