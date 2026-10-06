package co.edu.unicauca.identity_service.security;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;

import co.edu.unicauca.identity_service.config.ClaimsProperties;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Lectura de los custom claims de UrbanGuard desde un JWT.
 *
 * <p>Regla de autorización (secciones 23-24): el {@code rol} se toma SIEMPRE del
 * token (origen confiable), nunca de un valor enviado por el cliente en el
 * body/path. Si el claim falta, el resultado es {@code null} y quien lo consuma
 * decide el comportamiento (403, por ejemplo).
 *
 * <p>El {@code conjunto_id} ya no se lee aquí: este servicio no persiste ni
 * aísla datos por conjunto (usuario puro).
 */
public final class Claims {

    private Claims() {
    }

    public static String rol(Jwt jwt, ClaimsProperties props) {
        Object value = jwt.getClaim(props.rol());
        return value == null ? null : value.toString();
    }

    public static boolean superadmin(Jwt jwt, ClaimsProperties props) {
        Object value = jwt.getClaim(props.staff());
        return Boolean.TRUE.equals(value);
    }

    /**
     * Extrae el instante de autenticación interactiva (auth_time).
     * Soporta {@link Instant}, valores numéricos (segundos o milisegundos de época)
     * y cadenas ISO-8601 o numéricas.
     *
     * <p>Primero busca el claim namespaced configurado
     * ({@code https://urbanguard.com/auth_time}); si falta, acepta el claim
     * estándar {@code auth_time} que Auth0 emite en el token tras un login
     * interactivo. Sin este fallback, un login fresco desde la app seguía
     * respondiendo REAUTH_REQUIRED aunque las credenciales fueran correctas.
     */
    public static Optional<Instant> authTime(Jwt jwt, ClaimsProperties props) {
        if (jwt == null) {
            return Optional.empty();
        }
        String namespaced = props == null ? null : props.authTime();
        if (namespaced != null) {
            Optional<Instant> fromNamespaced = parseClaimValue(jwt.getClaim(namespaced));
            if (fromNamespaced.isPresent()) {
                return fromNamespaced;
            }
        }
        // Fallback al claim estándar de Auth0 / OIDC.
        return parseClaimValue(jwt.getClaim("auth_time"));
    }

    private static Optional<Instant> parseClaimValue(Object value) {
        if (value == null) {
            return Optional.empty();
        }
        if (value instanceof Instant instant) {
            return Optional.of(instant);
        }
        if (value instanceof Number number) {
            return Optional.of(toInstant(number.longValue()));
        }
        if (value instanceof String str && !str.isBlank()) {
            return parseStringClaim(str.trim());
        }
        return Optional.empty();
    }

    private static Instant toInstant(long epoch) {
        if (epoch > 100_000_000_000L) {
            return Instant.ofEpochMilli(epoch);
        }
        return Instant.ofEpochSecond(epoch);
    }

    private static Optional<Instant> parseStringClaim(String text) {
        try {
            return Optional.of(Instant.parse(text));
        } catch (DateTimeParseException ignored) {
            return parseEpochString(text);
        }
    }

    private static Optional<Instant> parseEpochString(String text) {
        try {
            return Optional.of(toInstant(Long.parseLong(text)));
        } catch (NumberFormatException ignored) {
            return Optional.empty();
        }
    }
}