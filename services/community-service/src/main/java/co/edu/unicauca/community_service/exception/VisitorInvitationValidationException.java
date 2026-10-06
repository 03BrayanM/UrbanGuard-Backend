package co.edu.unicauca.community_service.exception;

import org.springframework.http.HttpStatus;

public class VisitorInvitationValidationException extends RuntimeException {
    private final HttpStatus status;
    private final String reason;

    public VisitorInvitationValidationException(HttpStatus status, String reason, String message) {
        super(message);
        this.status = status;
        this.reason = reason;
    }

    public HttpStatus getStatus() { return status; }
    public String getReason() { return reason; }
}
