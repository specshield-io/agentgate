package com.specshield.agentgate.playground;

import com.specshield.agentgate.web.ProblemResponses;
import java.net.URI;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * A run refused before its stream opens: rendered as RFC 9457 problem+json by the application's exception handler,
 * with the type, detail and headers given here.
 */
final class PlaygroundException extends ErrorResponseException {

    private PlaygroundException(HttpStatus status, ProblemDetail problem, HttpHeaders headers) {
        super(status, problem, null);
        getHeaders().addAll(headers);
    }

    static PlaygroundException of(HttpStatus status, URI type, String title, String detail) {
        return of(status, type, title, detail, Map.of(), null);
    }

    static PlaygroundException of(
            HttpStatus status,
            URI type,
            String title,
            String detail,
            Map<String, Object> properties,
            Long retryAfterSeconds) {
        ProblemDetail problem = ProblemResponses.problem(status, type, title, detail, "/api/v1/playground/runs");
        properties.forEach(problem::setProperty);
        HttpHeaders headers = new HttpHeaders();
        if (retryAfterSeconds != null) {
            headers.set(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1, retryAfterSeconds)));
        }
        return new PlaygroundException(status, problem, headers);
    }
}
