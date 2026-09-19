package co.edu.unicauca.identity_service.exception;

import org.springframework.http.HttpStatus;

/** Conflicto por duplicado (409). También usado en la única carrera idempotente. */
public class UserAlreadyExistsException extends ApiException {

    public UserAlreadyExistsException(String message) {
        super(HttpStatus.CONFLICT, message);
    }
}