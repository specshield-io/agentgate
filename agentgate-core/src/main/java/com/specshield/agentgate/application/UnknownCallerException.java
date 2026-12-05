package com.specshield.agentgate.application;

/** The token is valid but does not name a user of a tenant here (or names no user at all). */
public class UnknownCallerException extends RuntimeException {

    public UnknownCallerException() {
        super("the caller is not a known user of a tenant");
    }
}
