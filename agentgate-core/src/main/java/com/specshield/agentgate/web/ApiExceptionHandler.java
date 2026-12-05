package com.specshield.agentgate.web;

import com.specshield.agentgate.application.NotFoundException;
import com.specshield.agentgate.application.StaleVersionException;
import com.specshield.agentgate.application.UnknownCallerException;
import com.specshield.agentgate.domain.ApprovalAlreadyDecidedException;
import com.specshield.agentgate.domain.IllegalTransitionException;
import com.specshield.agentgate.domain.InvalidInputException;
import com.specshield.agentgate.domain.NotPermittedException;
import com.specshield.agentgate.domain.TicketClosedException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Maps every exception reaching Spring MVC to RFC 9457 problem+json with a stable type. */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ProblemDetail> typeMismatch(MethodArgumentTypeMismatchException e, HttpServletRequest request) {
        return respond(
                HttpStatus.BAD_REQUEST,
                ProblemTypes.INVALID_PARAMETER,
                "Invalid parameter",
                "Parameter '" + e.getName() + "' has an invalid value.",
                request);
    }

    @ExceptionHandler(InvalidParameterException.class)
    ResponseEntity<ProblemDetail> invalidParameter(InvalidParameterException e, HttpServletRequest request) {
        return respond(
                HttpStatus.BAD_REQUEST, ProblemTypes.INVALID_PARAMETER, "Invalid parameter", e.getMessage(), request);
    }

    /** Domain validation. Its messages name the field and the rule, never the value. */
    @ExceptionHandler(InvalidInputException.class)
    ResponseEntity<ProblemDetail> invalidInput(InvalidInputException e, HttpServletRequest request) {
        return respond(
                HttpStatus.BAD_REQUEST,
                ProblemTypes.VALIDATION,
                "Invalid request",
                capitalize(e.getMessage()),
                request);
    }

    /** Missing, in another tenant, or not visible to the caller: deliberately indistinguishable (no enumeration). */
    @ExceptionHandler(NotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(NotFoundException e, HttpServletRequest request) {
        return respond(
                HttpStatus.NOT_FOUND, ProblemTypes.NOT_FOUND, "Not Found", capitalize(e.getMessage()) + ".", request);
    }

    @ExceptionHandler(NotPermittedException.class)
    ResponseEntity<ProblemDetail> notPermitted(NotPermittedException e, HttpServletRequest request) {
        return respond(
                HttpStatus.FORBIDDEN,
                ProblemTypes.FORBIDDEN,
                "Forbidden",
                "Your role does not allow this action (" + e.action() + ").",
                request);
    }

    @ExceptionHandler(UnknownCallerException.class)
    ResponseEntity<ProblemDetail> unknownCaller(UnknownCallerException e, HttpServletRequest request) {
        return respond(
                HttpStatus.FORBIDDEN,
                ProblemTypes.FORBIDDEN,
                "Forbidden",
                "The access token does not identify a user of a tenant.",
                request);
    }

    @ExceptionHandler(IllegalTransitionException.class)
    ResponseEntity<ProblemDetail> illegalTransition(IllegalTransitionException e, HttpServletRequest request) {
        ResponseEntity<ProblemDetail> response = respond(
                HttpStatus.CONFLICT,
                ProblemTypes.INVALID_STATE,
                "Not allowed in the current status",
                "The ticket is " + e.from() + "; " + e.command() + " is not allowed.",
                request);
        response.getBody().setProperty("currentStatus", e.from().name());
        return response;
    }

    @ExceptionHandler(TicketClosedException.class)
    ResponseEntity<ProblemDetail> ticketClosed(TicketClosedException e, HttpServletRequest request) {
        return respond(
                HttpStatus.CONFLICT,
                ProblemTypes.INVALID_STATE,
                "Not allowed in the current status",
                "The ticket is closed or cancelled.",
                request);
    }

    @ExceptionHandler(ApprovalAlreadyDecidedException.class)
    ResponseEntity<ProblemDetail> alreadyDecided(ApprovalAlreadyDecidedException e, HttpServletRequest request) {
        return respond(
                HttpStatus.CONFLICT,
                ProblemTypes.ALREADY_DECIDED,
                "Already decided",
                "This approval has been decided already.",
                request);
    }

    @ExceptionHandler({StaleVersionException.class, ObjectOptimisticLockingFailureException.class})
    ResponseEntity<ProblemDetail> staleVersion(RuntimeException e, HttpServletRequest request) {
        return respond(
                HttpStatus.CONFLICT,
                ProblemTypes.STALE_VERSION,
                "Stale version",
                "The ticket was changed by someone else. Read it again and retry.",
                request);
    }

    /** A database constraint caught a concurrent change (e.g. two completion requests). Never echoes the SQL. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ProblemDetail> integrity(DataIntegrityViolationException e, HttpServletRequest request) {
        log.warn("data integrity violation: {}", e.getClass().getSimpleName());
        return respond(
                HttpStatus.CONFLICT,
                ProblemTypes.CONFLICT,
                "Conflict",
                "The request conflicts with the current state. Read the ticket again and retry.",
                request);
    }

    /** Never leaks the exception: no message, class name, stack trace or SQL reaches the client. */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception e, HttpServletRequest request) {
        log.error("unhandled exception", e);
        return respond(
                HttpStatus.INTERNAL_SERVER_ERROR,
                ProblemTypes.INTERNAL_ERROR,
                "Internal error",
                "An unexpected error occurred.",
                request);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<Map<String, String>> errors = new ArrayList<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            errors.add(Map.of("field", fe.getField(), "message", String.valueOf(fe.getDefaultMessage())));
        }
        ProblemDetail problem = ex.getBody();
        problem.setType(ProblemTypes.VALIDATION);
        problem.setTitle("Invalid request");
        problem.setDetail("The request body has " + errors.size() + " invalid field(s).");
        problem.setProperty("errors", errors);
        return handleExceptionInternal(ex, problem, headers, status, request);
    }

    /**
     * Gives every framework-generated problem a stable type, a title and a detail. Spring often passes a null body here
     * and builds the ProblemDetail inside super, so the enrichment runs on the returned response.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, @Nullable Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, status, request);
        if (response != null && response.getBody() instanceof ProblemDetail problem) {
            if (problem.getType() == null
                    || "about:blank".equals(problem.getType().toString())) {
                problem.setType(typeFor(ex, status.value()));
            }
            String reason = HttpStatus.valueOf(status.value()).getReasonPhrase();
            if (problem.getTitle() == null) {
                problem.setTitle(reason);
            }
            if (problem.getDetail() == null) {
                problem.setDetail(reason);
            }
        }
        return response;
    }

    static URI typeFor(Exception ex, int status) {
        return switch (ex) {
            case MissingRequestHeaderException ignored -> ProblemTypes.MISSING_HEADER;
            case NoResourceFoundException ignored -> ProblemTypes.NOT_FOUND;
            case HttpRequestMethodNotSupportedException ignored -> ProblemTypes.METHOD_NOT_ALLOWED;
            case HttpMediaTypeNotSupportedException ignored -> ProblemTypes.UNSUPPORTED_MEDIA_TYPE;
            case HttpMediaTypeNotAcceptableException ignored -> ProblemTypes.NOT_ACCEPTABLE;
            default -> ProblemTypes.forStatus(status);
        };
    }

    private static String capitalize(String message) {
        return message.isEmpty() ? message : Character.toUpperCase(message.charAt(0)) + message.substring(1);
    }

    private static ResponseEntity<ProblemDetail> respond(
            HttpStatus status, URI type, String title, String detail, HttpServletRequest request) {
        return ResponseEntity.status(status)
                .body(ProblemResponses.problem(status, type, title, detail, request.getRequestURI()));
    }
}
