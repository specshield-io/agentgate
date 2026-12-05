package com.specshield.agentgate.persistence;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Builds a WHERE clause from fixed SQL fragments and named parameters. The first condition is always
 * {@code tenant_id = :tenantId}; values are only ever bound as parameters, never concatenated.
 */
final class SqlFilter {

    private final List<String> conditions = new ArrayList<>();
    private final Map<String, Object> params = new LinkedHashMap<>();

    SqlFilter(UUID tenantId) {
        conditions.add("tenant_id = :tenantId");
        params.put("tenantId", tenantId);
    }

    /** Adds {@code fragment} (which refers to {@code :name}) when {@code value} is not null. */
    SqlFilter and(String fragment, String name, Object value) {
        if (value != null) {
            conditions.add(fragment);
            params.put(name, value);
        }
        return this;
    }

    String where() {
        return " WHERE " + String.join(" AND ", conditions);
    }

    Map<String, Object> params() {
        return params;
    }
}
