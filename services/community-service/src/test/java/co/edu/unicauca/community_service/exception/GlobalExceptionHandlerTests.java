package co.edu.unicauca.community_service.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.ErrorResponseException;

class GlobalExceptionHandlerTests {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/complexes");

    @Test
    void shouldRenderApiExceptionWithItsOwnStatusAndMessage() {
        var response = handler.handleApi(
                new ApiException(HttpStatus.CONFLICT, "El conjunto ya existe"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().message()).isEqualTo("El conjunto ya existe");
        assertThat(response.getBody().path()).isEqualTo("/api/complexes");
        assertThat(response.getBody().error()).isEqualTo("Conflict");
    }

    @Test
    void shouldMapDataIntegrityViolationToConflict() {
        var response = handler.handleIntegrity(
                new DataIntegrityViolationException("uq_residential_complexes_natural_key"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().message())
                .isEqualTo("El conjunto ya existe o viola una restricción de unicidad");
    }

    @Test
    void shouldMapUnreadableBodyToBadRequest() {
        var response = handler.handleUnreadable(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).isEqualTo("Cuerpo de la petición inválido");
    }

    @Test
    void shouldMapTypeMismatchToBadRequest() {
        var response = handler.handleTypeMismatch(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).isEqualTo("Parámetro de la petición inválido");
    }

    @Test
    void shouldPreserveTheStatusOfAKnownWebError() {
        var response = handler.handleUnexpected(
                new ErrorResponseException(HttpStatus.NOT_FOUND), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().message()).isEqualTo("Not Found");
    }

    @Test
    void shouldFallBackTo500WhenTheWebErrorStatusIsNotAnHttpStatus() {
        var response = handler.handleUnexpected(
                new ErrorResponseException(HttpStatusCode.valueOf(599)), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().message()).isEqualTo("Error interno del servicio");
    }

    @Test
    void shouldFallBackTo500ForAnyOtherUnexpectedException() {
        var response = handler.handleUnexpected(new IllegalStateException("boom"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().message()).isEqualTo("Error interno del servicio");
    }
}
