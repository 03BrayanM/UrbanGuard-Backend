package co.edu.unicauca.identity_service.service;

import co.edu.unicauca.identity_service.client.auth0.Auth0Client;
import co.edu.unicauca.identity_service.exception.Auth0Exception;
import co.edu.unicauca.identity_service.exception.ExternalServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private static final String FAILURE_MESSAGE =
            "No fue posible procesar la solicitud en este momento. Intenta de nuevo más tarde.";

    private final Auth0Client auth0Client;

    public PasswordResetService(Auth0Client auth0Client) {
        this.auth0Client = auth0Client;
    }

    public void requestPasswordReset(String email) {
        try {
            auth0Client.requestPasswordReset(email.trim());
        } catch (Auth0Exception exception) {
            log.warn("Falló la solicitud de recuperación de contraseña en Auth0 (status={}, cause={})",
                    exception.getStatus().value(), failureCause(exception));
            HttpStatus status = exception.getStatus() == HttpStatus.SERVICE_UNAVAILABLE
                    ? HttpStatus.SERVICE_UNAVAILABLE
                    : HttpStatus.BAD_GATEWAY;
            throw new ExternalServiceException(status, FAILURE_MESSAGE);
        }
    }

    private String failureCause(Auth0Exception exception) {
        return switch (exception.getCode() == null ? "" : exception.getCode()) {
            case "PASSWORD_RESET_NOT_CONFIGURED" -> "configuration";
            case "AUTH0_UNAVAILABLE" -> "transport";
            default -> exception.getCause() == null ? "provider_response" : "client_error";
        };
    }
}
