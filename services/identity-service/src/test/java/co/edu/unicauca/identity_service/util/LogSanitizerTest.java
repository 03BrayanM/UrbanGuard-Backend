package co.edu.unicauca.identity_service.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LogSanitizerTest {

    @Test
    void sanitizeNeutralizaSaltosDeLineaYTabParaEvitarInyeccionDeLogs() {
        assertThat(LogSanitizer.sanitize("a\nb\rc\td")).isEqualTo("a_b_c_d");
        assertThat(LogSanitizer.sanitize("/api/users\r\nINFO forjado"))
                .isEqualTo("/api/users__INFO forjado");
    }

    @Test
    void sanitizeConservaValoresNormalesYConvierteNull() {
        assertThat(LogSanitizer.sanitize("/api/users")).isEqualTo("/api/users");
        assertThat(LogSanitizer.sanitize((String) null)).isEqualTo("null");
        assertThat(LogSanitizer.sanitize((Object) null)).isEqualTo("null");
        assertThat(LogSanitizer.sanitize((Object) 42)).isEqualTo("42");
    }

    @Test
    void correlationIdAceptaLetrasNumerosYGuionHasta64() {
        assertThat(LogSanitizer.isValidCorrelationId("cid-123")).isTrue();
        assertThat(LogSanitizer.isValidCorrelationId("A".repeat(64))).isTrue();
        assertThat(LogSanitizer.isValidCorrelationId("550e8400-e29b-41d4-a716-446655440000")).isTrue();
    }

    @Test
    void correlationIdRechazaFormatosInvalidos() {
        assertThat(LogSanitizer.isValidCorrelationId(null)).isFalse();
        assertThat(LogSanitizer.isValidCorrelationId("")).isFalse();
        assertThat(LogSanitizer.isValidCorrelationId("   ")).isFalse();
        assertThat(LogSanitizer.isValidCorrelationId("cid con espacios")).isFalse();
        assertThat(LogSanitizer.isValidCorrelationId("cid\nforjado")).isFalse();
        assertThat(LogSanitizer.isValidCorrelationId("A".repeat(65))).isFalse();
    }
}
