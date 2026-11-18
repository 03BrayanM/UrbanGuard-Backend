package co.edu.unicauca.api_gateway.filter;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LogSanitizerTest {

    @Test
    void sanitizeReplacesControlCharactersThatAllowLogInjection() {
        assertThat(LogSanitizer.sanitize("a\nb\rc\td")).isEqualTo("a_b_c_d");
        assertThat(LogSanitizer.sanitize("/api/complexes\r\nINFO fake log"))
                .isEqualTo("/api/complexes__INFO fake log");
    }

    @Test
    void sanitizeKeepsPlainValuesAndMapsNull() {
        assertThat(LogSanitizer.sanitize("/api/complexes")).isEqualTo("/api/complexes");
        assertThat(LogSanitizer.sanitize(null)).isEqualTo("null");
    }

    @Test
    void correlationIdAcceptsLettersDigitsAndDashUpTo64() {
        assertThat(LogSanitizer.isValidCorrelationId("abc-123")).isTrue();
        assertThat(LogSanitizer.isValidCorrelationId("A".repeat(64))).isTrue();
        assertThat(LogSanitizer.isValidCorrelationId("550e8400-e29b-41d4-a716-446655440000")).isTrue();
    }

    @Test
    void correlationIdRejectsInvalidFormat() {
        assertThat(LogSanitizer.isValidCorrelationId(null)).isFalse();
        assertThat(LogSanitizer.isValidCorrelationId("")).isFalse();
        assertThat(LogSanitizer.isValidCorrelationId("bad id con espacios")).isFalse();
        assertThat(LogSanitizer.isValidCorrelationId("line\nbreak")).isFalse();
        assertThat(LogSanitizer.isValidCorrelationId("A".repeat(65))).isFalse();
    }
}
