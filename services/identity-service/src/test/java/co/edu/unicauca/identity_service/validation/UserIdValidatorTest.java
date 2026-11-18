package co.edu.unicauca.identity_service.validation;

import org.junit.jupiter.api.Test;

import co.edu.unicauca.identity_service.exception.BadRequestException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserIdValidatorTest {

    @Test
    void aceptaSubjectsDeAuth0Reales() {
        assertThat(UserIdValidator.validate("auth0|u1")).isEqualTo("auth0|u1");
        assertThat(UserIdValidator.validate("auth0|gateway-test-user")).isEqualTo("auth0|gateway-test-user");
        assertThat(UserIdValidator.validate("google-oauth2|1134567890")).isEqualTo("google-oauth2|1134567890");
    }

    @Test
    void rechazaValoresSinFormatoProveedorIdentificador() {
        assertThatThrownBy(() -> UserIdValidator.validate(null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> UserIdValidator.validate("")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> UserIdValidator.validate("sin-pipe")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> UserIdValidator.validate("|soloId")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> UserIdValidator.validate("auth0|")).isInstanceOf(BadRequestException.class);
    }

    @Test
    void rechazaEntradasConEspaciosSaltosDeLineaOExcesoDeLongitud() {
        assertThatThrownBy(() -> UserIdValidator.validate("auth0|usuario con espacios"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> UserIdValidator.validate("auth0|usuario\nINFO forjado"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> UserIdValidator.validate("auth0|" + "A".repeat(191)))
                .isInstanceOf(BadRequestException.class);
    }
}
