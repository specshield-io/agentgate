package com.specshield.agentgate.application;

/**
 * The thing does not exist <em>for this caller</em>: it is missing, belongs to another tenant, or the caller may not
 * see it. The three cases are deliberately indistinguishable, so ids cannot be probed across tenants.
 */
public class NotFoundException extends RuntimeException {

    private final String kind;

    public NotFoundException(String kind) {
        super(kind + " not found");
        this.kind = kind;
    }

    public String kind() {
        return kind;
    }
}
