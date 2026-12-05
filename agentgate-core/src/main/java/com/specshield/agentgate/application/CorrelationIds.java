package com.specshield.agentgate.application;

import java.util.UUID;
import org.slf4j.MDC;

/** The correlation id of the current request (MDC key {@code correlationId}), or a fresh one. */
public final class CorrelationIds {

    public static final String MDC_KEY = "correlationId";

    private CorrelationIds() {}

    public static String current() {
        String id = MDC.get(MDC_KEY);
        return id == null || id.isBlank() || id.length() > 64
                ? UUID.randomUUID().toString()
                : id;
    }
}
