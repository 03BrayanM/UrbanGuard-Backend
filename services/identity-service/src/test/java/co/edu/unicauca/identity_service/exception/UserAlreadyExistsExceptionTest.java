package co.edu.unicauca.identity_service.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class UserAlreadyExistsExceptionTest {

    @Test
    void conservaElMensajeYUsaConflicto() {
        UserAlreadyExistsException exception = new UserAlreadyExistsException("usuario duplicado");

        assertThat(exception.getMessage()).isEqualTo("usuario duplicado");
        assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exception.getCause()).isNull();
    }
}
