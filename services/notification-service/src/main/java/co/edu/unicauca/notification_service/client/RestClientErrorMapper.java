package co.edu.unicauca.notification_service.client;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;

import co.edu.unicauca.notification_service.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

final class RestClientErrorMapper {

    private RestClientErrorMapper() {
    }

    static ApiException invalidResponse(String service) {
        return new ApiException(HttpStatus.BAD_GATEWAY, "Respuesta inválida del servicio de " + service);
    }

    static ApiException status(RestClientResponseException ex, String service, String label) {
        int status = ex.getStatusCode().value();
        if (status == 401) {
            return new ApiException(HttpStatus.UNAUTHORIZED, label + " no autorizada");
        }
        if (status == 403) {
            return new ApiException(HttpStatus.FORBIDDEN, label + " sin acceso");
        }
        return new ApiException(HttpStatus.BAD_GATEWAY,
                "Servicio de " + service + " no respondió correctamente");
    }

    static ApiException access(ResourceAccessException ex, String service) {
        if (hasCause(ex, HttpTimeoutException.class) || hasCause(ex, SocketTimeoutException.class)) {
            return new ApiException(HttpStatus.GATEWAY_TIMEOUT, "Tiempo de espera agotado para " + service);
        }
        if (hasCause(ex, ConnectException.class)) {
            return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Servicio de " + service + " no disponible");
        }
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Servicio de " + service + " no disponible");
    }

    private static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
        }
        return false;
    }
}
