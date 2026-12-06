package com.specshield.agentgate.auth.web;

import com.specshield.agentgate.auth.clients.ClientMetadataDocuments;
import com.specshield.agentgate.auth.clients.Scopes;
import com.specshield.agentgate.auth.users.DemoPersonas;
import java.net.URI;
import java.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * The consent screen: who is asking (client name, where it sends you back to, whether it is identified by a metadata
 * document), what it may do in plain English, and what it can never do.
 */
@Controller
class ConsentController {

    private final RegisteredClientRepository clients;
    private final OAuth2AuthorizationConsentService consents;

    ConsentController(RegisteredClientRepository clients, OAuth2AuthorizationConsentService consents) {
        this.clients = clients;
        this.consents = consents;
    }

    record ScopeView(String value, String description, boolean alreadyGranted) {}

    @GetMapping("/oauth2/consent")
    String consent(
            Principal principal,
            Model model,
            @RequestParam("client_id") String clientId,
            @RequestParam(name = "scope", defaultValue = "") String scope,
            @RequestParam("state") String state) {
        RegisteredClient client = clients.findByClientId(clientId);
        if (client == null) {
            return "redirect:/error";
        }
        OAuth2AuthorizationConsent previous = consents.findById(client.getId(), principal.getName());
        Set<String> granted = previous == null ? Set.of() : previous.getScopes();
        List<ScopeView> scopes = new ArrayList<>();
        for (String s : Scopes.DESCRIPTIONS.keySet()) {
            if (List.of(scope.split(" ")).contains(s)) {
                scopes.add(new ScopeView(s, Scopes.describe(s), granted.contains(s)));
            }
        }
        Set<String> hosts = new LinkedHashSet<>();
        boolean loopbackOnly = !client.getRedirectUris().isEmpty();
        for (String uri : client.getRedirectUris()) {
            String host = host(uri);
            hosts.add(host);
            loopbackOnly &= List.of("localhost", "127.0.0.1", "[::1]").contains(host);
        }
        model.addAttribute("clientId", clientId);
        model.addAttribute("clientName", client.getClientName());
        model.addAttribute("metadataDocument", ClientMetadataDocuments.isMetadataUrl(clientId));
        model.addAttribute("redirectHosts", hosts);
        model.addAttribute("loopbackOnly", loopbackOnly);
        model.addAttribute("scopes", scopes);
        model.addAttribute("state", state);
        model.addAttribute(
                "persona", DemoPersonas.byUsername(principal.getName()).orElse(null));
        model.addAttribute("username", principal.getName());
        return "consent";
    }

    static String host(String uri) {
        try {
            URI parsed = new URI(uri);
            return parsed.getHost() != null ? parsed.getHost() : parsed.getScheme() + ":";
        } catch (java.net.URISyntaxException e) {
            return "(invalid)";
        }
    }
}
