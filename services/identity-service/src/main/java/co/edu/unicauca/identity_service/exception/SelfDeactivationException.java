package co.edu.unicauca.identity_service.exception;

import org.springframework.http.HttpStatus;

/**
 * Conflicto de estado con el actor (409): un superadministrador no puede
 * desactivar su propia cuenta. Guardia de seguridad que evita dejar la
 * plataforma sin administradores por una operación accidental o malintencionada.
 * Se lanza antes de tocar Auth0 o la BD (fail fast, sin efectos parciales).
 */
public class SelfDeactivationException extends ApiException {

    public SelfDeactivationException(String message) {
        super(HttpStatus.CONFLICT, message);
    }
}
