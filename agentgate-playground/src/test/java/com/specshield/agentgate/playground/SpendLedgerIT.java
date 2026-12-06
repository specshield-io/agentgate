package com.specshield.agentgate.playground;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** AG-P02 at the ledger: the day's spend in PostgreSQL (migration V5), atomic under concurrent runs, per UTC day. */
class SpendLedgerIT {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    static JdbcClient jdbc;

    /** A clock the test moves. */
    static final class TestClock extends Clock {
        Instant now = Instant.parse("2026-12-07T23:59:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    TestClock clock;
    SpendLedger ledger;

    @BeforeAll
    static void startDatabase() {
        POSTGRES.start();
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setUrl(POSTGRES.getJdbcUrl());
        ds.setUser(POSTGRES.getUsername());
        ds.setPassword(POSTGRES.getPassword());
        // The real schema: agentgate-core's migrations, V5 included.
        Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration")
                .load()
                .migrate();
        jdbc = JdbcClient.create(ds);
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @BeforeEach
    void emptyLedger() {
        jdbc.sql("DELETE FROM playground_spend").update();
        clock = new TestClock();
        ledger = new SpendLedger(jdbc, clock);
    }

    @Test
    @DisplayName("AG-P02 spend adds up per UTC day, counts runs, never goes negative, and starts again at midnight")
    void spendPerUtcDay() {
        assertThat(ledger.spentToday()).isEqualByComparingTo("0");

        ledger.record(new BigDecimal("0.012345"));
        ledger.record(new BigDecimal("0.000655"));
        ledger.record(new BigDecimal("-1"));

        assertThat(ledger.spentToday()).isEqualByComparingTo("0.013");
        assertThat(jdbc.sql("SELECT runs FROM playground_spend")
                        .query(Integer.class)
                        .single())
                .isEqualTo(3);
        assertThat(ledger.secondsUntilReset()).isEqualTo(60);

        clock.now = Instant.parse("2026-12-08T00:00:01Z");
        assertThat(ledger.spentToday()).as("a new UTC day").isEqualByComparingTo("0");
        ledger.record(new BigDecimal("0.5"));
        assertThat(ledger.spentToday()).isEqualByComparingTo("0.5");
        assertThat(jdbc.sql("SELECT count(*) FROM playground_spend")
                        .query(Long.class)
                        .single())
                .isEqualTo(2);
    }

    @Test
    @DisplayName("AG-P02 concurrent runs are all booked: one atomic upsert each, no lost update")
    void concurrentRunsAreAllBooked() throws Exception {
        List<Future<?>> runs = new ArrayList<>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 40; i++) {
                runs.add(pool.submit(() -> ledger.record(new BigDecimal("0.01"))));
            }
        }
        for (Future<?> run : runs) {
            run.get();
        }
        assertThat(ledger.spentToday()).isEqualByComparingTo("0.40");
        assertThat(jdbc.sql("SELECT runs FROM playground_spend")
                        .query(Integer.class)
                        .single())
                .isEqualTo(40);
    }
}
