package co.edu.unicauca.identity_service.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ExternalServiceExceptionTest {

    @Test
    void constructorConMensajeExponeStatusYMensaje() {
        ExternalServiceException exception = new ExternalServiceException(
                HttpStatus.BAD_GATEWAY, "fallo externo");

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(exception.getMessage()).isEqualTo("fallo externo");
        assertThat(exception.getCause()).isNull();
    }

    @Test
    void constructorConCausaExponeLaCausa() {
        IOException cause = new IOException("timeout");
        ExternalServiceException exception = new ExternalServiceException(
                HttpStatus.SERVICE_UNAVAILABLE, "servicio no disponible", cause);

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(exception.getMessage()).isEqualTo("servicio no disponible");
        assertThat(exception.getCause()).isSameAs(cause);
    }
}
