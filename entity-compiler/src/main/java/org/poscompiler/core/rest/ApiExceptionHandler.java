package org.poscompiler.core.rest;

import org.poscompiler.core.exception.InvalidCsvFileException;
import org.poscompiler.core.exception.XmlPostException;
import org.poscompiler.user.exception.InvalidUserDataException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler({InvalidUserDataException.class, InvalidCsvFileException.class})
    public ResponseEntity<Map<String, String>> handleInvalidData(RuntimeException e) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(Map.of("error", "Invalid input data", "message", e.getMessage()));
    }

    @ExceptionHandler(XmlPostException.class)
    public ResponseEntity<Map<String, Object>> handlePostError(XmlPostException e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", "Failed to post XML to Enactor");
        body.put("message", e.getMessage());
        if (e.getUrl() != null) {
            body.put("url", e.getUrl());
        }
        if (e.getStatusCode() != null) {
            body.put("statusCode", e.getStatusCode());
        }
        if (e.getResponseBody() != null && !e.getResponseBody().isBlank()) {
            body.put("responseBody", e.getResponseBody());
        }
        if (e.getCause() != null) {
            body.put("cause", rootCauseDescription(e));
            if (e.getCause().getMessage() != null) {
                body.put("detail", e.getCause().getMessage());
            }
        }
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(body);
    }

    @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<Map<String, String>> handleBadRequest(Exception e) {
        return ResponseEntity.badRequest()
                .body(Map.of("error", "Bad request", "message", e.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleGeneric(Exception e) {
        return ResponseEntity.internalServerError()
                .body(Map.of("error", "Internal server error", "message", rootCauseDescription(e)));
    }

    private String rootCauseDescription(Throwable t) {
        Throwable cause = t;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        String msg = cause.getMessage();
        return cause.getClass().getSimpleName() + (msg != null ? ": " + msg : "");
    }
}
