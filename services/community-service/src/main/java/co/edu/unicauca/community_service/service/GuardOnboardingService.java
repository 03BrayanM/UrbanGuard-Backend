package co.edu.unicauca.community_service.service;

import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.request.CreateGuardRequest;
import co.edu.unicauca.community_service.dto.response.CreateGuardResponse;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Orquestación del alta de vigilante (HU-009). Llamadas a identity intercaladas
 * con la escritura local; la frontera JDBC vive en {@link GuardCreationTransaction}.
 */
@Service
public class GuardOnboardingService {

    private final IdentityClient identityClient;
    private final GuardCreationTransaction creation;
    private final ResidentialComplexRepository complexes;
    private final MembershipRepository memberships;

    public GuardOnboardingService(IdentityClient identityClient, GuardCreationTransaction creation,
            ResidentialComplexRepository complexes, MembershipRepository memberships) {
        this.identityClient = identityClient;
        this.creation = creation;
        this.complexes = complexes;
        this.memberships = memberships;
    }

    public CreateGuardResponse create(UUID complexId, CreateGuardRequest request, String originalJwt) {
        UUID adminId = identityClient.currentUserId(originalJwt);
        ResidentialComplex complex = complexes.findById(complexId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Conjunto no encontrado"));

        if (!memberships.existsByUserIdAndComplex_IdAndRole(adminId, complexId, MembershipRole.ADMIN)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Acceso denegado");
        }

        String organizationId = complex.getAuth0OrganizationId();
        if (organizationId == null || organizationId.isBlank()) {
            throw new ApiException(HttpStatus.BAD_GATEWAY,
                    "El conjunto no tiene organización Auth0 asociada");
        }

        IdentityClient.StaffUser staff = identityClient.createStaffUser(
                request.email(), request.nombres(), request.apellidos(), request.telefono());

        identityClient.promoteRole(staff.userId(), "GUARD");

        identityClient.addOrganizationMember(organizationId, staff.userId(), "GUARD");

        try {
            Membership membership = creation.create(staff.publicId(), complexId);
            return new CreateGuardResponse(
                    membership.getId(),
                    staff.publicId(),
                    staff.email() != null ? staff.email() : request.email(),
                    staff.nombres() != null ? staff.nombres() : request.nombres(),
                    MembershipRole.GUARD);
        } catch (RuntimeException ex) {
            if (staff.created()) {
                compensate(staff.userId(), originalJwt);
            }
            throw ex;
        }
    }

    /** Desactiva la cuenta recién creada si falló la membresía local (best-effort). */
    private void compensate(String auth0Subject, String originalJwt) {
        try {
            identityClient.deactivateUser(auth0Subject, originalJwt);
        } catch (RuntimeException ignored) {
            // Best-effort: si Auth0 no permite desactivarla, el reintento idempotente
            // del alta vuelve a provisionar la cuenta.
        }
    }
}
