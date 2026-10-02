package co.edu.unicauca.identity_service.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class Auth0ExceptionTest {

    @Test
    void todosLosConstructoresConservanStatusMensajeYCodigo() {
        IOException cause = new IOException("conexión");

        Auth0Exception simple = new Auth0Exception(HttpStatus.BAD_GATEWAY, "error");
        Auth0Exception withCode = new Auth0Exception(HttpStatus.CONFLICT, "duplicado", "B0001");
        Auth0Exception withCause = new Auth0Exception(HttpStatus.SERVICE_UNAVAILABLE, "caído", cause);
        Auth0Exception withCodeAndCause = new Auth0Exception(HttpStatus.BAD_GATEWAY, "error", "E42", cause);

        assertThat(simple.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(simple.getMessage()).isEqualTo("error");
        assertThat(simple.getCode()).isNull();
        assertThat(withCode.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(withCode.getCode()).isEqualTo("B0001");
        assertThat(withCause.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(withCause.getMessage()).isEqualTo("caído");
        assertThat(withCause.getCode()).isNull();
        assertThat(withCause.getCause()).isSameAs(cause);
        assertThat(withCodeAndCause.getCode()).isEqualTo("E42");
        assertThat(withCodeAndCause.getCause()).isSameAs(cause);
    }
}
