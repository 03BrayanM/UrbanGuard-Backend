package co.edu.unicauca.community_service.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Set;
import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.CreateJoinRequest;
import co.edu.unicauca.community_service.exception.ApiException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Path;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class StrictRequestParserTests {

    private static final UUID COMPLEX_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID UNIT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private Validator validator;
    private StrictRequestParser parser;

    @BeforeEach
    void setUp() {
        validator = mock(Validator.class);
        parser = new StrictRequestParser(new ObjectMapper(), validator);
    }

    @Test
    void shouldParseAValidBody() {
        CreateJoinRequest parsed = parser.parse(
                "{\"complexId\":\"" + COMPLEX_ID + "\",\"unitId\":\"" + UNIT_ID + "\"}",
                CreateJoinRequest.class);

        assertThat(parsed.complexId()).isEqualTo(COMPLEX_ID);
        assertThat(parsed.unitId()).isEqualTo(UNIT_ID);
    }

    @Test
    void shouldRejectUnknownProperties() {
        assertThatThrownBy(() -> parser.parse(
                "{\"complexId\":\"" + COMPLEX_ID + "\",\"unitId\":\"" + UNIT_ID + "\",\"rol\":\"ADMIN\"}",
                CreateJoinRequest.class))
                .isInstanceOfSatisfying(ApiException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(org.springframework.http.HttpStatus.BAD_REQUEST);
                    assertThat(ex.getMessage()).isEqualTo("Cuerpo de la petición inválido");
                });
    }

    @Test
    void shouldRejectTrailingTokens() {
        assertThatThrownBy(() -> parser.parse(
                "{\"complexId\":\"" + COMPLEX_ID + "\",\"unitId\":\"" + UNIT_ID + "\"}{\"rol\":\"ADMIN\"}",
                CreateJoinRequest.class))
                .isInstanceOf(ApiException.class)
                .hasMessage("Cuerpo de la petición inválido");
    }

    @Test
    void shouldRejectMalformedJson() {
        assertThatThrownBy(() -> parser.parse("{not-json", CreateJoinRequest.class))
                .isInstanceOf(ApiException.class)
                .hasMessage("Cuerpo de la petición inválido");
    }

    @Test
    void shouldRejectAJsonNullLiteral() {
        assertThatThrownBy(() -> parser.parse("null", CreateJoinRequest.class))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getMessage()).isEqualTo("Solicitud inválida"));
    }

    @Test
    void shouldReportEveryConstraintViolation() {
        ConstraintViolation<CreateJoinRequest> complexViolation = violation("complexId", "no debe ser nulo");
        ConstraintViolation<CreateJoinRequest> unitViolation = violation("unitId", "no debe ser nulo");
        when(validator.validate(any(CreateJoinRequest.class)))
                .thenReturn(Set.of(complexViolation, unitViolation));

        assertThatThrownBy(() -> parser.parse("{\"complexId\":null,\"unitId\":null}", CreateJoinRequest.class))
                .isInstanceOfSatisfying(ApiException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(org.springframework.http.HttpStatus.BAD_REQUEST);
                    assertThat(ex.getMessage())
                            .startsWith("Validación fallida. ")
                            .contains("complexId: no debe ser nulo")
                            .contains("unitId: no debe ser nulo");
                });
    }

    @SuppressWarnings("unchecked")
    private static ConstraintViolation<CreateJoinRequest> violation(String property, String message) {
        ConstraintViolation<CreateJoinRequest> violation = mock(ConstraintViolation.class);
        Path path = mock(Path.class);
        when(path.toString()).thenReturn(property);
        when(violation.getPropertyPath()).thenReturn(path);
        when(violation.getMessage()).thenReturn(message);
        return violation;
    }
}
