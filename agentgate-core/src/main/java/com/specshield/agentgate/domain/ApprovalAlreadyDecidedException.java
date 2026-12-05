package com.specshield.agentgate.domain;

/** The approval was decided already; a second decision is refused. */
public class ApprovalAlreadyDecidedException extends IllegalStateException {

    public ApprovalAlreadyDecidedException() {
        super("approval already decided");
    }
}
