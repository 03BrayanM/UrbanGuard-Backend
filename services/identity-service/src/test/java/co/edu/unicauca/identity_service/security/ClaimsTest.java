package co.edu.unicauca.identity_service.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;

import co.edu.unicauca.identity_service.config.ClaimsProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Cobertura de {@link Claims#authTime}: el claim namespaced tiene prioridad y el
 * claim estándar {@code auth_time} sirve como fallback (tokens de Auth0 que no
 * pasan por la Action de enriquecimiento).
 */
@DisplayName("Claims.authTime")
class ClaimsTest {

    private static final ClaimsProperties PROPS = new ClaimsProperties(
            "https://urbanguard.com/rol",
            "https://urbanguard.com/staff",
            "https://urbanguard.com/auth_time");

    private static Jwt jwtWith(Object namespaced, Object standard) {
        Jwt jwt = mock(Jwt.class);
        lenient().when(jwt.getClaim("https://urbanguard.com/auth_time")).thenReturn(namespaced);
        lenient().when(jwt.getClaim("auth_time")).thenReturn(standard);
        return jwt;
    }

    @Nested
    @DisplayName("claim namespaced")
    class Namespaced {

        @Test
        @DisplayName("Instant se devuelve tal cual")
        void instantSeDevuelveTalCual() {
            Instant now = Instant.now();
            assertThat(Claims.authTime(jwtWith(now, null), PROPS)).contains(now);
        }

        @Test
        @DisplayName("Número en segundos de época se interpreta como segundos")
        void numeroEnSegundos() {
            Instant expected = Instant.ofEpochSecond(1_791_045_785L);
            assertThat(Claims.authTime(jwtWith(1_791_045_785L, null), PROPS)).contains(expected);
        }

        @Test
        @DisplayName("Número en milisegundos de época se interpreta como millis")
        void numeroEnMilis() {
            Instant expected = Instant.ofEpochMilli(1_791_045_785_000L);
            assertThat(Claims.authTime(jwtWith(1_791_045_785_000L, null), PROPS)).contains(expected);
        }

        @Test
        @DisplayName("Cadena ISO-8601 se parsea")
        void cadenaIso() {
            Instant expected = Instant.parse("2026-10-03T16:57:24Z");
            assertThat(Claims.authTime(jwtWith("2026-10-03T16:57:24Z", null), PROPS)).contains(expected);
        }
    }

    @Nested
    @DisplayName("fallback al claim estándar")
    class Fallback {

        @Test
        @DisplayName("Sin namespaced pero con auth_time estándar en segundos → se usa el estándar")
        void usaEstandarCuandoFaltaNamespaced() {
            Instant expected = Instant.ofEpochSecond(1_791_045_785L);
            Jwt jwt = jwtWith(null, 1_791_045_785L);
            assertThat(Claims.authTime(jwt, PROPS)).contains(expected);
        }

        @Test
        @DisplayName("Con ambos presentes gana el namespaced")
        void namespacedTienePrioridad() {
            Instant namespaced = Instant.ofEpochSecond(1_791_045_785L);
            Instant standard = Instant.ofEpochSecond(1_000_000_000L);
            assertThat(Claims.authTime(jwtWith(namespaced, standard), PROPS)).contains(namespaced);
        }

        @Test
        @DisplayName("Sin ninguno → vacío")
        void vacioCuandoFaltanAmbos() {
            assertThat(Claims.authTime(jwtWith(null, null), PROPS)).isEmpty();
        }

        @Test
        @DisplayName("Cadena inválida → vacío (sin lanzar)")
        void cadenaInvalidaDaVacio() {
            Jwt jwt = jwtWith("no-es-fecha", "tampoco");
            assertThat(Claims.authTime(jwt, PROPS)).isEmpty();
        }

        @Test
        @DisplayName("Jwt nulo → vacío (sin lanzar)")
        void jwtNulo() {
            assertThat(Claims.authTime(null, PROPS)).isEmpty();
        }

        @Test
        @DisplayName("Props nulas: igual resuelve el claim estándar")
        void propsNulasUsanEstandar() {
            Jwt jwt = mock(Jwt.class);
            lenient().when(jwt.getClaim("auth_time")).thenReturn(1_791_045_785L);
            assertThat(Claims.authTime(jwt, null)).contains(Instant.ofEpochSecond(1_791_045_785L));
        }

        @Test
        @DisplayName("Claim numérico como cadena (segundos y millis) se parsea")
        void cadenaNumerica() {
            assertThat(Claims.authTime(jwtWith("1791045785", null), PROPS))
                    .contains(Instant.ofEpochSecond(1_791_045_785L));
            assertThat(Claims.authTime(jwtWith("1791045785000", null), PROPS))
                    .contains(Instant.ofEpochMilli(1_791_045_785_000L));
        }

        @Test
        @DisplayName("Claim de tipo no soportado → vacío (sin lanzar)")
        void tipoNoSoportadoDaVacio() {
            assertThat(Claims.authTime(jwtWith(Boolean.TRUE, null), PROPS)).isEmpty();
        }
    }

    @Test
    @DisplayName("rol y superadmin leen sus claims configurados")
    void rolYSuperadmin() {
        Jwt jwt = mock(Jwt.class);
        when(jwt.getClaim("https://urbanguard.com/rol")).thenReturn("ADMIN");
        when(jwt.getClaim("https://urbanguard.com/staff")).thenReturn(Boolean.TRUE);
        assertThat(Claims.rol(jwt, PROPS)).isEqualTo("ADMIN");
        assertThat(Claims.superadmin(jwt, PROPS)).isTrue();
    }
}
