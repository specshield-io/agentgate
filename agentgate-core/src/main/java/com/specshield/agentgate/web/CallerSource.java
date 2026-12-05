package com.specshield.agentgate.web;

import com.specshield.agentgate.application.Caller;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;

/**
 * Who is calling, from the authenticated request. Implemented by the application module (from the bearer token);
 * empty when the request carries no usable identity (anonymous, or a token that names no tenant user).
 */
public interface CallerSource {

    Optional<Caller> current(HttpServletRequest request);
}
