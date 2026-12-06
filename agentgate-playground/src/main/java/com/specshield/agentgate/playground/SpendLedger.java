package com.specshield.agentgate.playground;

import com.specshield.agentgate.application.DemoData;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The playground's estimated spend per UTC day, in the database ({@code playground_spend}, migration V5): it survives
 * restarts and both demo resets, and is shared by every instance. Updated with one atomic upsert per run.
 */
@Component
class SpendLedger {

    private final JdbcClient jdbc;
    private final Clock clock;

    SpendLedger(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    BigDecimal spentToday() {
        return jdbc.sql("SELECT spent_usd FROM playground_spend WHERE tenant_id = ? AND day_start = ?")
                .param(DemoData.TENANT_DEMO_PUBLIC)
                .param(Timestamp.from(dayStart(clock.instant())))
                .query(BigDecimal.class)
                .optional()
                .orElse(BigDecimal.ZERO);
    }

    void record(BigDecimal costUsd) {
        Instant now = clock.instant();
        jdbc.sql("""
                        INSERT INTO playground_spend (tenant_id, day_start, spent_usd, runs, updated_at)
                        VALUES (?, ?, ?, 1, ?)
                        ON CONFLICT (tenant_id, day_start) DO UPDATE
                        SET spent_usd = playground_spend.spent_usd + EXCLUDED.spent_usd,
                            runs = playground_spend.runs + 1,
                            updated_at = EXCLUDED.updated_at""")
                .param(DemoData.TENANT_DEMO_PUBLIC)
                .param(Timestamp.from(dayStart(now)))
                .param(costUsd.max(BigDecimal.ZERO))
                .param(Timestamp.from(now))
                .update();
    }

    /** Seconds until the next UTC midnight, when the budget starts again. */
    long secondsUntilReset() {
        Instant now = clock.instant();
        return ChronoUnit.SECONDS.between(now, dayStart(now).plus(1, ChronoUnit.DAYS));
    }

    static Instant dayStart(Instant at) {
        return at.atOffset(ZoneOffset.UTC).truncatedTo(ChronoUnit.DAYS).toInstant();
    }
}
