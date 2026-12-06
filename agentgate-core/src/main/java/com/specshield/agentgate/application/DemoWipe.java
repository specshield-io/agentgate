package com.specshield.agentgate.application;

/**
 * Port: empties every table of the demo data set, for the nightly reset. Both audit logs included: the demo starts
 * again from a clean, synthetic history (ADR 0007). Implemented by persistence.
 */
public interface DemoWipe {

    void wipeAll();
}
