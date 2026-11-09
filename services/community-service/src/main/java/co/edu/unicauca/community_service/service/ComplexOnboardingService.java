package co.edu.unicauca.community_service.service;

import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.service.activation.ActivationCodeVerifier;
import co.edu.unicauca.community_service.dto.request.CreateComplexRequest;
import co.edu.unicauca.community_service.dto.response.CreateComplexResponse;
import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class ComplexOnboardingService {

    private static final Logger log = LoggerFactory.getLogger(ComplexOnboardingService.class);

    private final ActivationCodeVerifier verifier;
    private final IdentityClient identityClient;
    private final ComplexCreationTransaction creation;
    private final ResidentialComplexRepository complexes;
    private final MembershipRepository memberships;

    public ComplexOnboardingService(ActivationCodeVerifier verifier, IdentityClient identityClient,
            ComplexCreationTransaction creation, ResidentialComplexRepository complexes,
            MembershipRepository memberships) {
        this.verifier = verifier;
        this.identityClient = identityClient;
        this.creation = creation;
        this.complexes = complexes;
        this.memberships = memberships;
    }

    public CreateComplexResponse create(CreateComplexRequest request, String originalJwt) {
        verifier.verify(request.activationCode());
        UUID userId = identityClient.currentUserId(originalJwt);

        Optional<ResidentialComplex> existing = complexes.findByNameAndAddressAndCity(
                request.name(), request.address(), request.city());
        if (existing.isPresent()) {
            return idempotentResponse(userId, existing.get());
        }

        UUID complexId = UUID.randomUUID();
        String organizationId = identityClient.createAuth0Organization(complexId, request.name(), originalJwt);
        try {
            return creation.create(userId, complexId, organizationId, request);
        } catch (RuntimeException ex) {
            compensate(organizationId, originalJwt);
            throw ex;
        }
    }

    /**
     * Reintento idempotente (doble clic / timeout de respuesta): si el mismo
     * creador ya tiene este conjunto, se devuelve lo ya creado sin repetir la
     * organización; si pertenece a otro usuario, 409.
     */
    private CreateComplexResponse idempotentResponse(UUID userId, ResidentialComplex complex) {
        Optional<Membership> membership = memberships.findByUserIdAndComplex_IdAndActiveTrue(userId, complex.getId());
        if (membership.isPresent()) {
            return new CreateComplexResponse(complex.getId(), membership.get().getId(), membership.get().getRole());
        }
        throw new ApiException(HttpStatus.CONFLICT,
                "Ya existe un conjunto registrado con esos datos");
    }

    /** Rollback de Auth0 si falló la escritura local (best-effort). */
    private void compensate(String organizationId, String originalJwt) {
        try {
            identityClient.deleteAuth0Organization(organizationId, originalJwt);
        } catch (RuntimeException ex) {
            log.warn("No se pudo compensar la organización {} tras fallar la persistencia local", organizationId, ex);
        }
    }
}