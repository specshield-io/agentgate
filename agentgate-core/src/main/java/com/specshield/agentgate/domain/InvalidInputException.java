package com.specshield.agentgate.domain;

/**
 * Input that breaks a domain rule (length, format, a missing reason). The message names the field and the rule, never
 * the value, so it is safe to return to the caller.
 */
public class InvalidInputException extends IllegalArgumentException {

    public InvalidInputException(String message) {
        super(message);
    }
}
