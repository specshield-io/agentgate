package com.specshield.agentgate.portal;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * The portal is a single-page app: its own routes answer with index.html, and the browser renders the screen. Only
 * the listed paths, so every other unknown path stays a 403 or 404.
 */
@Controller
public class PortalRoutes {

    /** Client-side routes of portal/src/App.tsx. Keep in step with it and with SecurityConfig. */
    public static final String[] ROUTES = {
        "/callback", "/signed-out", "/requests", "/board", "/approvals", "/audit", "/agent-activity", "/playground"
    };

    @GetMapping({
        "/callback",
        "/signed-out",
        "/requests",
        "/board",
        "/approvals",
        "/audit",
        "/agent-activity",
        "/playground"
    })
    // The array above and this list must match; PortalRoutesTest checks it.
    String portal() {
        return "forward:/index.html";
    }
}
