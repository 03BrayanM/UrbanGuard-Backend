package co.edu.unicauca.identity_service.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.SQLException;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

class GlobalExceptionHandlerTest {

    private GlobalExceptionHandler handler;
    private HttpServletRequest request;

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
        request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/test");
        MDC.clear();
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void cuerpoInvalidoDevuelveBadRequest() {
        ResponseEntity<ApiError> response = handler.handleUnreadable(
                mock(HttpMessageNotReadableException.class), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).isEqualTo("Cuerpo de la petición inválido o mal formado");
        assertThat(response.getBody().path()).isEqualTo("/api/test");
    }

    @Test
    void tipoDeParametroInvalidoIncluyeElNombre() {
        MethodArgumentTypeMismatchException exception = mock(MethodArgumentTypeMismatchException.class);
        when(exception.getName()).thenReturn("id");

        ResponseEntity<ApiError> response = handler.handleTypeMismatch(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).isEqualTo("Parámetro 'id' inválido");
    }

    @Test
    void integridadDevuelveConflictoSinExponerLaCausa() {
        DataIntegrityViolationException exception = new DataIntegrityViolationException(
                "wrapper", new SQLException("detalle interno"));

        ResponseEntity<ApiError> response = handler.handleIntegrity(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).isEqualTo("El usuario ya existe o viola una restricción de unicidad");
    }

    @Test
    void cuentaInhabilitadaDevuelveForbiddenConCodigoYMensajeEspecificos() {
        ResponseEntity<ApiError> response = handler.handleAccountDisabled(new AccountDisabledException(), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo(AccountDisabledException.ERROR_CODE);
        assertThat(response.getBody().message()).isEqualTo(AccountDisabledException.DEFAULT_MESSAGE);
    }

    @Test
    void errorGenericoDevuelveInternalServerErrorOcultandoElDetalle() {
        ResponseEntity<ApiError> response = handler.handleGeneric(
                new IllegalStateException("secreto interno"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).isEqualTo("Error interno del servicio");
        assertThat(response.getBody().message()).doesNotContain("secreto interno");
    }
}
