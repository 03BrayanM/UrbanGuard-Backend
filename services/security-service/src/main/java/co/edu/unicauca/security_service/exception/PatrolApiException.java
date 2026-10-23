package co.edu.unicauca.security_service.exception;

import org.springframework.http.HttpStatus;

public final class PatrolApiException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final Object details;

    public PatrolApiException(HttpStatus status, String code, String message) {
        this(status, code, message, null);
    }
    public PatrolApiException(HttpStatus status, String code, String message, Object details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details;
    }
    public HttpStatus status() { return status; }
    public String code() { return code; }
    public Object details() { return details; }
}
