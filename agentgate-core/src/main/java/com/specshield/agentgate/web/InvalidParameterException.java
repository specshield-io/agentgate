package com.specshield.agentgate.web;

/** A query or path parameter has a value outside its range. The message names the parameter and the rule. */
class InvalidParameterException extends RuntimeException {

    InvalidParameterException(String message) {
        super(message);
    }
}
