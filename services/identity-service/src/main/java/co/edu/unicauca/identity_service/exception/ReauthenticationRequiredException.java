package co.edu.unicauca.identity_service.exception;

import org.springframework.http.HttpStatus;

/**
 * Lanzada cuando se requiere reautenticación fresca (por ejemplo para cambio de contraseña)
 * y el claim auth_time no está presente o supera la antigüedad máxima permitida.
 */
public class ReauthenticationRequiredException extends ApiException {

    public ReauthenticationRequiredException(String message) {
        super(HttpStatus.UNAUTHORIZED, message);
    }

    public ReauthenticationRequiredException() {
        this("REAUTH_REQUIRED");
    }
}
