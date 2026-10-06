package co.edu.unicauca.identity_service.dto;

/**
 * Respuesta con la URL del ticket de cambio de contraseña generado por Auth0.
 * La URL es sensible (credencial temporal) y se envía con Cache-Control: no-store.
 */
public record PasswordChangeTicketResponse(String url) {
}
