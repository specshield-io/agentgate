package com.specshield.agentgate.portal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;

class PortalRoutesTest {

    @Test
    @DisplayName("the forwarded paths equal PortalRoutes.ROUTES (the list SecurityConfig permits)")
    void routesMatchMapping() throws Exception {
        GetMapping mapping = PortalRoutes.class.getDeclaredMethod("portal").getAnnotation(GetMapping.class);
        assertThat(mapping.value()).containsExactly(PortalRoutes.ROUTES);
        assertThat(new PortalRoutes().portal()).isEqualTo("forward:/index.html");
    }

    @Test
    @DisplayName("every portal route of App.tsx is forwarded, so a reload on it works")
    void routesMatchPortal() throws Exception {
        String app = Files.readString(Path.of("../portal/src/App.tsx"));
        for (String route : PortalRoutes.ROUTES) {
            if (route.equals("/callback") || route.equals("/signed-out")) {
                continue; // handled by the sign-in code (state/auth.tsx), not by a <Route>
            }
            assertThat(app).contains("path=\"" + route + "\"");
        }
    }
}
