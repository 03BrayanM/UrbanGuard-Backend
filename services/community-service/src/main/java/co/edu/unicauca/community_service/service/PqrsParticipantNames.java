package co.edu.unicauca.community_service.service;

import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.exception.ApiException;
import org.springframework.stereotype.Component;

/**
 * Resuelve nombres visibles para la bandeja administrativa.
 *
 * <p>Identity es un servicio externo: si está caído o el usuario ya no existe,
 * la bandeja no debe fallar. En ese caso se usa un nombre genérico según el rol
 * del participante.
 */
@Component
public class PqrsParticipantNames {

    public static final String AUTHOR_FALLBACK = "Residente";
    public static final String RESPONDER_FALLBACK = "Administrador";

    private final IdentityClient identity;

    public PqrsParticipantNames(IdentityClient identity) {
        this.identity = identity;
    }

    /** Nombre del residente que creó la PQRS. */
    public String authorName(UUID userId) {
        return resolve(userId, AUTHOR_FALLBACK);
    }

    /** Nombre del administrador que respondió la PQRS. */
    public String responderName(UUID userId) {
        return resolve(userId, RESPONDER_FALLBACK);
    }

    private String resolve(UUID userId, String fallback) {
        if (userId == null) {
            return fallback;
        }
        try {
            IdentityClient.UserDetails details = identity.getUser(userId);
            if (details == null) {
                return fallback;
            }
            String fullName = join(details.nombres(), details.apellidos());
            return fullName.isBlank() ? fallback : fullName;
        } catch (ApiException ex) {
            return fallback;
        }
    }

    private static String join(String nombres, String apellidos) {
        String first = nombres == null ? "" : nombres.trim();
        String last = apellidos == null ? "" : apellidos.trim();
        return (first + " " + last).trim();
    }
}
