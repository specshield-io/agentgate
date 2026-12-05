package com.specshield.agentgate.application;

/** Identity of this deployment: what is running, and from which commit. */
public record ServiceInfo(String name, String version, String gitSha) {}
