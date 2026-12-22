package com.manikumar.classifier.errors;

import java.net.http.HttpTimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class ApiErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiErrorHandler.class);

    public record ErrMsg(String error) {}

    private ResponseEntity<ErrMsg> sendErr(HttpStatusCode code, String msg) {
        return ResponseEntity.status(code).body(new ErrMsg(msg));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrMsg> badJson(HttpMessageNotReadableException ex) {
        return sendErr(HttpStatus.BAD_REQUEST, "invalid or missing json body");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrMsg> statusIssue(ResponseStatusException ex) {
        String note = ex.getReason() != null && !ex.getReason().isBlank()
            ? ex.getReason()
            : "request failed";
        return sendErr(ex.getStatusCode(), note);
    }

    @ExceptionHandler(RestClientResponseException.class)
    public ResponseEntity<ErrMsg> providerIssue(RestClientResponseException ex) {
        int code = ex.getStatusCode().value();
        log.warn("ai provider returned status {}", code);
        if (code == 429) {
            return sendErr(HttpStatus.TOO_MANY_REQUESTS, "ai provider rate limit hit");
        }
        if (code == 401) {
            return sendErr(HttpStatus.UNAUTHORIZED, "invalid or unactivated api key");
        }
        if (code == 403) {
            return sendErr(HttpStatus.BAD_GATEWAY, "api key rejected or missing permission");
        }
        return sendErr(HttpStatus.BAD_GATEWAY, "ai provider returned " + code);
    }

    @ExceptionHandler(ResourceAccessException.class)
    public ResponseEntity<ErrMsg> networkIssue(ResourceAccessException ex) {
        if (hasTimeout(ex)) {
            log.warn("ai provider request timed out");
            return sendErr(HttpStatus.GATEWAY_TIMEOUT, "ai provider timed out");
        }
        log.warn("could not reach ai provider: {}", ex.getMessage());
        return sendErr(HttpStatus.BAD_GATEWAY, "could not reach ai provider");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrMsg> fallbackIssue(Exception ex) {
        if (ex instanceof ErrorResponse err) {
            HttpStatusCode status = err.getStatusCode();
            String msg = switch (status.value()) {
                case 404 -> "endpoint not found";
                case 405 -> "method not allowed";
                case 415 -> "content type must be application/json";
                default -> "request failed";
            };
            return sendErr(status, msg);
        }
        log.error("unhandled server error", ex);
        return sendErr(HttpStatus.INTERNAL_SERVER_ERROR, "something went wrong");
    }

    private boolean hasTimeout(Throwable start) {
        Throwable current = start;
        for (int i = 0; current != null && i < 10; i++) {
            if (current instanceof HttpTimeoutException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}