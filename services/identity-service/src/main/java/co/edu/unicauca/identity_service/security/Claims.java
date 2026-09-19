package co.edu.unicauca.identity_service.security;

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
}