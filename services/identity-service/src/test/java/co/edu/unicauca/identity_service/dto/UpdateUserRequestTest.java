package co.edu.unicauca.identity_service.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class UpdateUserRequestTest {

    @Test
    void conservaLosCamposRecibidos() {
        UpdateUserRequest request = new UpdateUserRequest("Ana", "Gómez", "+57 300 1234567");

        assertThat(request.nombres()).isEqualTo("Ana");
        assertThat(request.apellidos()).isEqualTo("Gómez");
        assertThat(request.telefono()).isEqualTo("+57 300 1234567");
    }

    @Test
    void permiteCamposOpcionalesNulos() {
        UpdateUserRequest request = new UpdateUserRequest(null, null, null);

        assertThat(request.nombres()).isNull();
        assertThat(request.apellidos()).isNull();
        assertThat(request.telefono()).isNull();
    }
}
