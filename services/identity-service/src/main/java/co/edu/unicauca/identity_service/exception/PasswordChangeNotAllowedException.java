package co.edu.unicauca.identity_service.exception;

import org.springframework.http.HttpStatus;

/**
 * Lanzada cuando el tipo de cuenta no permite generar tickets de cambio de contraseña
 * (por ejemplo cuentas federadas o sociales cuyo subject no comienza por "auth0|").
 */
public class PasswordChangeNotAllowedException extends ApiException {

    public PasswordChangeNotAllowedException(String message) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
}
