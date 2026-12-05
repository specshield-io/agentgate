package com.specshield.agentgate.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import java.util.Properties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.info.BuildProperties;

class MetaServiceTest {

    @Test
    @DisplayName("reports the build version and git commit")
    void reportsBuildAndCommit() {
        Properties props = new Properties();
        props.setProperty("version", "1.2.3");
        MetaService service = new MetaService(Optional.of(new BuildProperties(props)), "abc1234");

        assertThat(service.info()).isEqualTo(new ServiceInfo("agentgate", "1.2.3", "abc1234"));
    }

    @Test
    @DisplayName("says unknown when build info or commit are missing")
    void unknownWhenMissing() {
        assertThat(new MetaService(Optional.empty(), " ").info())
                .isEqualTo(new ServiceInfo("agentgate", "unknown", "unknown"));
        assertThat(new MetaService(Optional.empty(), null).info().gitSha()).isEqualTo("unknown");
    }
}
