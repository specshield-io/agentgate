package com.specshield.agentgate.domain;

/** What a user may do inside their tenant. An agent acts with the role of the user it acts for, never more. */
public enum Role {
    /** Raises tickets and sees only their own. */
    REQUESTER,
    /** Works tickets: assigns technicians, starts work, requests completion. */
    STAFF,
    /** Everything staff can do, plus deciding completion approvals and cancelling any ticket. */
    SUPERVISOR;

    public boolean worksTickets() {
        return this == STAFF || this == SUPERVISOR;
    }
}
