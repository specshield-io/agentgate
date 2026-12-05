package com.specshield.agentgate.application;

/** The caller changed a ticket based on an old version; it must read the ticket again. */
public class StaleVersionException extends RuntimeException {

    public StaleVersionException() {
        super("the ticket was changed by someone else; read it again");
    }
}
