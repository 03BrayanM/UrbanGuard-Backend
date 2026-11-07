package co.edu.unicauca.identity_service.exception;

import org.springframework.http.HttpStatus;

/**
 * El actor está autenticado pero su cuenta está inhabilitada (403).
 *
 * <p>Exclusivamente para el intento de uso de una cuenta desactivada
 * (soft delete de HU-006): el usuario existe, sus credenciales fueron válidas
 * en su momento, y el rechazo es por el estado de la cuenta, no por la
 * identidad. No reutilizar para errores de permisos ni de credenciales: esos
 * conservan sus propias excepciones (403 genérico / 401).
 *
 * <p>La app inicia sesión directamente en Auth0, que gobierna el acceso con
 * {@code blocked}; esta excepción cubre los flujos autenticados donde el espejo
 * local indica una cuenta inactiva. El backend responde con
 * {@code code=ACCOUNT_DISABLED} para que el cliente distinga este caso del 403
 * genérico de permisos.
 */
public class AccountDisabledException extends ApiException {

    /** Código identificador estable para el contrato de errores del cliente. */
    public static final String ERROR_CODE = "ACCOUNT_DISABLED";

    /** Mensaje de negocio: explica el estado y la acción, sin exponer detalles internos. */
    public static final String DEFAULT_MESSAGE =
            "Tu cuenta se encuentra inhabilitada. Por favor, comunícate con el servicio de soporte.";

    public AccountDisabledException() {
        super(HttpStatus.FORBIDDEN, DEFAULT_MESSAGE);
    }

    public AccountDisabledException(String message) {
        super(HttpStatus.FORBIDDEN, message);
    }
}
