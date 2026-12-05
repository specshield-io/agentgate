package com.specshield.agentgate.domain;

/**
 * Who performed an action. Every audited action records one of these (AGENTS.md: agents are untrusted callers and
 * every agent action is audited with {@link #AGENT}).
 */
public enum ActorType {
    /** A person using the portal or the REST API with their own session. */
    HUMAN,
    /** An AI agent acting through an OAuth client (MCP or the playground). Never trusted to approve or close. */
    AGENT;

    /** Only people may take decisions such as approving completion; agents may only request them. */
    public boolean mayDecideApprovals() {
        return this == HUMAN;
    }
}
