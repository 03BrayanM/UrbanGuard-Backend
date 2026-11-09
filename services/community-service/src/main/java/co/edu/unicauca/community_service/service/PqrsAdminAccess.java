package co.edu.unicauca.community_service.service;

import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Autorización común de la gestión administrativa de PQRS.
 *
 * <p>Compartida por la consulta de la bandeja y por el cambio de estado para que
 * ambas rutas respondan igual ante un conjunto inexistente (404) o un usuario
 * sin rol ADMIN en ese conjunto (403).
 */
@Component
public class PqrsAdminAccess {

    private final IdentityClient identity;
    private final ResidentialComplexRepository complexes;
    private final MembershipRepository memberships;

    public PqrsAdminAccess(IdentityClient identity, ResidentialComplexRepository complexes,
            MembershipRepository memberships) {
        this.identity = identity;
        this.complexes = complexes;
        this.memberships = memberships;
    }

    /** Devuelve el id del administrador o lanza la excepción HTTP adecuada. */
    public UUID requireAdmin(UUID complexId, String bearer) {
        UUID adminId = identity.currentUserId(bearer);
        if (!complexes.existsById(complexId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Conjunto no encontrado");
        }
        if (!memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(
                adminId, complexId, MembershipRole.ADMIN)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Acceso denegado");
        }
        return adminId;
    }
}
