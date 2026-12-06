package com.specshield.agentgate.application;

/**
 * Port: empties demo data for the resets (ADR 0007, ADR 0008). Both run through database functions owned by the
 * schema owner, so the application role needs no DELETE or TRUNCATE grant on the append-only audit tables.
 * Implemented by persistence.
 */
public interface DemoWipe {

    /** The nightly reset: every table of the demo data set, both audit logs included. */
    void wipeAll();

    /** The hourly reset: every row of the playground's tenant, demo-public, and nothing else. */
    void wipePublicDemo();
}
