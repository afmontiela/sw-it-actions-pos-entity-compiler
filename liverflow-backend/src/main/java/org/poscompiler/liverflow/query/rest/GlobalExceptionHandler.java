package org.poscompiler.liverflow.query.rest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Central error → HTTP translation for controllers under {@code org.poscompiler.liverflow.rest}.
 *
 * <p><strong>Scope is deliberate</strong>: {@code basePackages} restricts the advice to the
 * REST package so it does NOT intercept errors from {@code /actuator/**} (which has its own
 * health-group response contract) nor from any future non-REST path Spring may route.
 *
 * <p>Logs 4xx at WARN (one line, no stacktrace), 5xx at ERROR (with stacktrace) so the
 * log reflects the actual severity. The HTTP body for 500 never includes the stacktrace
 * — clients get a generic message and the server log is the source of truth.
 */
@RestControllerAdvice(basePackages = "org.poscompiler.liverflow.query.rest")
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(PipelineNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(PipelineNotFoundException ex,
                                                        HttpServletRequest request) {
        log.warn("404 Not Found: method={} path={} cause={}",
                request.getMethod(), request.getRequestURI(), ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("NOT_FOUND", ex.getMessage(), request.getRequestURI()));
    }

    @ExceptionHandler({
            IllegalArgumentException.class,
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class
    })
    public ResponseEntity<ErrorResponse> handleBadRequest(Exception ex,
                                                          HttpServletRequest request) {
        String message = formatBadRequestMessage(ex);
        log.warn("400 Bad Request: method={} path={} cause={}",
                request.getMethod(), request.getRequestURI(), message);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponse("BAD_REQUEST", message, request.getRequestURI()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex,
                                                          HttpServletRequest request) {
        log.error("500 Internal Error: method={} path={}",
                request.getMethod(), request.getRequestURI(), ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse(
                        "INTERNAL_ERROR",
                        "An unexpected error occurred processing the request",
                        request.getRequestURI()));
    }

    private String formatBadRequestMessage(Exception ex) {
        if (ex instanceof MethodArgumentTypeMismatchException mismatch) {
            Object value = mismatch.getValue();
            return "Invalid value for parameter '" + mismatch.getName() + "': '" + value + "'";
        }
        if (ex instanceof MissingServletRequestParameterException missing) {
            return "Missing required parameter: '" + missing.getParameterName() + "'";
        }
        return ex.getMessage() == null ? "Bad request" : ex.getMessage();
    }
}
