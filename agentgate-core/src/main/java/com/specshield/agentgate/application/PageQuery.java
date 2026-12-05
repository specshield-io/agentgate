package com.specshield.agentgate.application;

/** A page request: zero-based page number and a size of 1 to {@value #MAX_SIZE}; larger sizes are clamped. */
public record PageQuery(int page, int size) {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 50;

    public PageQuery {
        if (page < 0) {
            throw new IllegalArgumentException("page must not be negative");
        }
        if (size < 1) {
            throw new IllegalArgumentException("size must be at least 1");
        }
        size = Math.min(size, MAX_SIZE);
    }

    public long offset() {
        return (long) page * size;
    }
}
