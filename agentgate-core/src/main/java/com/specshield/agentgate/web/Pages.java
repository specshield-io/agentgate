package com.specshield.agentgate.web;

import com.specshield.agentgate.application.PageQuery;

/** Query parameters {@code page} and {@code size}: sizes above the maximum are clamped, invalid values are 400. */
final class Pages {

    private Pages() {}

    static PageQuery of(int page, int size) {
        if (page < 0) {
            throw new InvalidParameterException("Parameter 'page' must be 0 or more.");
        }
        if (size < 1) {
            throw new InvalidParameterException("Parameter 'size' must be 1 or more.");
        }
        return new PageQuery(page, size);
    }
}
