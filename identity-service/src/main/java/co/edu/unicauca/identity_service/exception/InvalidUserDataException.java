package co.edu.unicauca.identity_service.exception;

import org.springframework.http.HttpStatus;

/** Datos semánticamente inválidos (p.ej. PUT sin rol/conjuntoId). 422. */
public class InvalidUserDataException extends ApiException {

    public InvalidUserDataException(String message) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, message);
    }
}