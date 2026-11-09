package co.edu.unicauca.community_service.service;

import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class ApartmentCensusAccess {

    private final IdentityClient identity;
    private final ResidentialComplexRepository complexes;
    private final MembershipRepository memberships;

    public ApartmentCensusAccess(
            IdentityClient identity,
            ResidentialComplexRepository complexes,
            MembershipRepository memberships) {
        this.identity = identity;
        this.complexes = complexes;
        this.memberships = memberships;
    }

    public void requireAccess(UUID complexId, String bearer, String estado) {
        if (!complexes.existsById(complexId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Conjunto no encontrado");
        }
        UUID userId = identity.currentUserId(bearer);
        if (memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(
                userId, complexId, MembershipRole.ADMIN)) {
            return;
        }
        boolean activeGuard = memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(
                userId, complexId, MembershipRole.GUARD);
        if (activeGuard && (estado == null || estado.isBlank() || "activos".equalsIgnoreCase(estado.trim()))) {
            return;
        }
        throw new ApiException(HttpStatus.FORBIDDEN, "Acceso denegado");
    }
}
