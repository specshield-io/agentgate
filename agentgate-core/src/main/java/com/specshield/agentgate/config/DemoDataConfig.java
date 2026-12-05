package com.specshield.agentgate.config;

import com.specshield.agentgate.application.DemoData;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Seeds the synthetic demo data at startup when {@code agentgate.demo.seed-on-startup} is true and the database is empty. */
@Configuration(proxyBeanMethods = false)
public class DemoDataConfig {

    @Bean
    @ConditionalOnBooleanProperty("agentgate.demo.seed-on-startup")
    ApplicationRunner demoDataSeeder(DemoData demoData) {
        return args -> demoData.seedIfEmpty();
    }
}
