package com.specshield.agentgate.auth.web;

import com.specshield.agentgate.auth.config.AuthProperties;
import com.specshield.agentgate.auth.users.DemoPersonas;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/** The demo sign-in page: says it is a demo, lists the six personas and the (public, demo-only) password. */
@Controller
class LoginController {

    private final AuthProperties properties;

    LoginController(AuthProperties properties) {
        this.properties = properties;
    }

    @GetMapping("/login")
    String login(Model model) {
        model.addAttribute("personas", DemoPersonas.ALL);
        model.addAttribute("password", properties.demoPassword());
        return "login";
    }
}
