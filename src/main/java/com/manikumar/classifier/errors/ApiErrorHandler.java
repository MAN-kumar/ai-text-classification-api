package com.manikumar.classifier.errors;

import java.net.http.HttpTimeoutException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class ApiErrorHandler {

    private ResponseEntity sendErr(HttpStatus code, String msg) {
        return ResponseEntity.status(code).body(Map.of("error", msg));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity badJson(HttpMessageNotReadableException ex) {
        return sendErr(HttpStatus.BAD_REQUEST, "invalid or missing json body");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity statusIssue(ResponseStatusException ex) {
        String note = ex.getReason() != null ? ex.getReason() : "request failed";
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of("error", note));
    }

    @ExceptionHandler(RestClientResponseException.class)
    public ResponseEntity providerIssue(RestClientResponseException ex) {
        int code = ex.getStatusCode().value();
        if (code == 429) {
            return sendErr(HttpStatus.TOO_MANY_REQUESTS, "ai provider rate limit hit");
        }
        if (code == 401) {
            return sendErr(HttpStatus.UNAUTHORIZED, "invalid or unactivated api key");
        }
        return sendErr(HttpStatus.BAD_GATEWAY, "ai provider returned " + code);
    }

    @ExceptionHandler(ResourceAccessException.class)
    public ResponseEntity networkIssue(ResourceAccessException ex) {
        if (ex.getCause() instanceof HttpTimeoutException) {
            return sendErr(HttpStatus.GATEWAY_TIMEOUT, "ai provider timed out");
        }
        return sendErr(HttpStatus.BAD_GATEWAY, "could not reach ai provider");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity fallbackIssue(Exception ex) {
        return sendErr(HttpStatus.INTERNAL_SERVER_ERROR, "something went wrong");
    }
}