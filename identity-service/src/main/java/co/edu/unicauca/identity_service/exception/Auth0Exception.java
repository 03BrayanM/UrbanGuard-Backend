package co.edu.unicauca.identity_service.exception;

import org.springframework.http.HttpStatus;

/**
 * Fallo al llamar a la Auth0 Management API.
 * <ul>
 *   <li>502 si Auth0 responde error (la identidad puede quedar a medias).</li>
 *   <li>503 si Auth0 no está disponible (timeout / no responde).</li>
 * </ul>
 * {@code code} conserva (solo en logs) el código de error de Auth0 para
 * diagnósticos; nunca se expone al cliente. Nunca se filtran details de Auth0.
 */
public class Auth0Exception extends ApiException {

    private final String code;

    public Auth0Exception(HttpStatus status, String message) {
        this(status, message, null, null);
    }

    public Auth0Exception(HttpStatus status, String message, String code) {
        this(status, message, code, null);
    }

    public Auth0Exception(HttpStatus status, String message, Throwable cause) {
        this(status, message, null, cause);
    }

    public Auth0Exception(HttpStatus status, String message, String code, Throwable cause) {
        super(status, message, cause);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}