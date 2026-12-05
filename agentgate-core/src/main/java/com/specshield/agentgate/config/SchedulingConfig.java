package com.specshield.agentgate.config;

import com.specshield.agentgate.application.IdempotencyService;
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

    @Bean
    IdempotencyCleanupJob idempotencyCleanupJob(LockProvider lockProvider, IdempotencyService idempotency) {
        return new IdempotencyCleanupJob(new DefaultLockingTaskExecutor(lockProvider), idempotency);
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
