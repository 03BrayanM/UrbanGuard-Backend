package co.edu.unicauca.identity_service.exception;

import org.springframework.http.HttpStatus;

/** Un token aceptado por el decoder no representa una identidad correlacionable. */
public final class InvalidAuthenticatedSubjectException extends ApiException {

    public InvalidAuthenticatedSubjectException() {
        super(HttpStatus.UNAUTHORIZED, "El token no contiene un subject válido");
    }
}
