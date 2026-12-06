package com.specshield.agentgate.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.specshield.agentgate.application.MetaService;
import jakarta.servlet.RequestDispatcher;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/** The web layer without a Spring context: controllers and the problem+json mapping. */
class WebLayerTest {

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(
                        new MetaController(new MetaService(Optional.empty(), "abc1234", false)), new ProbeController())
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /api/v1/meta reports name, version and commit")
    void meta() throws Exception {
        mvc.perform(get("/api/v1/meta"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("agentgate"))
                .andExpect(jsonPath("$.version").value("unknown"))
                .andExpect(jsonPath("$.gitSha").value("abc1234"))
                .andExpect(jsonPath("$.dataResetsAt").doesNotExist());
    }

    @Test
    @DisplayName("an unexpected exception is a 500 problem without internals")
    void unexpected() throws Exception {
        mvc.perform(get("/probe/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:agentgate:problem:internal-error"))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."))
                .andExpect(content()
                        .string(org.hamcrest.Matchers.not(
                                org.hamcrest.Matchers.containsString("secret-internal-message"))));
    }

    @Test
    @DisplayName("an invalid path parameter is a 400 invalid-parameter problem")
    void typeMismatch() throws Exception {
        mvc.perform(get("/probe/number/not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:agentgate:problem:invalid-parameter"))
                .andExpect(jsonPath("$.detail").value("Parameter 'n' has an invalid value."));
    }

    @Test
    @DisplayName("an invalid body is a 400 validation problem listing the fields")
    void validation() throws Exception {
        mvc.perform(post("/probe/body").contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:agentgate:problem:validation-error"))
                .andExpect(jsonPath("$.errors[0].field").value("title"));
    }

    @Test
    @DisplayName("framework errors get stable types: missing header, method, media type")
    void frameworkErrors() throws Exception {
        mvc.perform(get("/probe/header"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:agentgate:problem:missing-request-header"));
        mvc.perform(post("/api/v1/meta"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.type").value("urn:agentgate:problem:method-not-allowed"));
        mvc.perform(post("/probe/body").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.type").value("urn:agentgate:problem:unsupported-media-type"));
        mvc.perform(post("/probe/body").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:agentgate:problem:malformed-request"))
                .andExpect(jsonPath("$.title").value("Bad Request"));
        mvc.perform(get("/api/v1/meta").accept(MediaType.APPLICATION_XML)).andExpect(status().isNotAcceptable());
    }

    @Test
    @DisplayName("the error page answers with problem+json for errors outside Spring MVC")
    void errorController() {
        ProblemErrorController controller = new ProblemErrorController();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/error");
        request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 404);
        request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/missing");

        ProblemDetail problem = controller.error(request).getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getStatus()).isEqualTo(404);
        assertThat(problem.getType()).isEqualTo(ProblemTypes.NOT_FOUND);
        assertThat(String.valueOf(problem.getInstance())).isEqualTo("/missing");

        assertThat(controller
                        .error(new MockHttpServletRequest())
                        .getStatusCode()
                        .value())
                .isEqualTo(500);
        MockHttpServletRequest odd = new MockHttpServletRequest();
        odd.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 999);
        assertThat(controller.error(odd).getStatusCode().value()).isEqualTo(500);
    }

    @Test
    @DisplayName("problems written outside MVC have every RFC 9457 member and extensions")
    void problemWriter() throws Exception {
        ProblemResponses responses = new ProblemResponses(JsonMapper.builder().build());
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/things");
        MockHttpServletResponse response = new MockHttpServletResponse();
        ProblemDetail problem =
                ProblemResponses.problem(HttpStatus.FORBIDDEN, ProblemTypes.FORBIDDEN, "Forbidden", "No.", null);
        problem.setProperty("hint", "x");

        responses.write(request, response, problem);

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(response.getContentAsString())
                .contains("\"type\":\"urn:agentgate:problem:forbidden\"")
                .contains("\"instance\":\"/api/v1/things\"")
                .contains("\"hint\":\"x\"");
    }

    record Body(@NotBlank String title) {}

    @RestController
    static class ProbeController {

        @GetMapping("/probe/boom")
        String boom() {
            throw new IllegalStateException("secret-internal-message");
        }

        @GetMapping("/probe/number/{n}")
        String number(@PathVariable int n) {
            return String.valueOf(n);
        }

        @GetMapping("/probe/header")
        String header(@RequestHeader("X-Required") String value) {
            return value;
        }

        @PostMapping("/probe/body")
        String body(@Valid @RequestBody Body body) {
            return body.title();
        }
    }
}
