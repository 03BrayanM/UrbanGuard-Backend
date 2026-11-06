package co.edu.unicauca.identity_service.exception;

import org.springframework.http.HttpStatus;

public class ProfilePhotoException extends ApiException {
    public ProfilePhotoException(HttpStatus status, String message) {
        super(status, message);
    }
}
