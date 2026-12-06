package com.specshield.agentgate.config;

import com.specshield.agentgate.application.DemoData;
import com.specshield.agentgate.application.IdempotencyService;
import com.specshield.agentgate.application.MetaService;
import java.time.Duration;
import java.time.Instant;
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Housekeeping jobs. Each runs under a ShedLock database lock, so with several instances only one runs it. Disable with
 * {@code agentgate.jobs.enabled=false} (tests do).
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty(name = "agentgate.jobs.enabled", matchIfMissing = true)
public class SchedulingConfig {

    /** When the nightly reset runs; the portal banner shows it (GET /api/v1/meta). */
    public static final String RESET_TIME = MetaService.RESET_TIME;

    @Bean
    IdempotencyCleanupJob idempotencyCleanupJob(LockProvider lockProvider, IdempotencyService idempotency) {
        return new IdempotencyCleanupJob(new DefaultLockingTaskExecutor(lockProvider), idempotency);
    }

    @Bean
    @ConditionalOnBooleanProperty("agentgate.demo.nightly-reset")
    DemoResetJob demoResetJob(LockProvider lockProvider, DemoData demoData) {
        return new DemoResetJob(new DefaultLockingTaskExecutor(lockProvider), demoData);
    }

    /** Empties and re-seeds the synthetic demo data every night at {@value #RESET_TIME}, as the portal banner says. */
    public static class DemoResetJob {

        static final String LOCK = "demo-reset";

        private final LockingTaskExecutor locks;
        private final DemoData demoData;

        DemoResetJob(LockingTaskExecutor locks, DemoData demoData) {
            this.locks = locks;
            this.demoData = demoData;
        }

        @Scheduled(cron = "0 0 3 * * *", zone = "UTC")
        public void run() {
            locks.executeWithLock(
                    (Runnable) demoData::reset,
                    new LockConfiguration(Instant.now(), LOCK, Duration.ofMinutes(10), Duration.ofMinutes(5)));
        }
    }

    /** Deletes expired idempotency keys once an hour. */
    public static class IdempotencyCleanupJob {

        static final String LOCK = "idempotency-cleanup";

        private final LockingTaskExecutor locks;
        private final IdempotencyService idempotency;

        IdempotencyCleanupJob(LockingTaskExecutor locks, IdempotencyService idempotency) {
            this.locks = locks;
            this.idempotency = idempotency;
        }

        @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
        public void run() {
            locks.executeWithLock(
                    (Runnable) idempotency::purgeExpired,
                    new LockConfiguration(Instant.now(), LOCK, Duration.ofMinutes(10), Duration.ofMinutes(1)));
        }
    }
}
