package com.specshield.agentgate.domain;

/** The actor may not perform this action. The message names the action, never the actor's data. */
public class NotPermittedException extends RuntimeException {

    private final String action;

    public NotPermittedException(String action) {
        super("not permitted: " + action);
        this.action = action;
    }

    public String action() {
        return action;
    }
}
