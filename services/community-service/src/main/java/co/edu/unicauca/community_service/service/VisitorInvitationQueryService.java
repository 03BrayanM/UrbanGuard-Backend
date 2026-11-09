package co.edu.unicauca.community_service.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.response.VisitorInvitationCodeResponse;
import co.edu.unicauca.community_service.dto.response.VisitorInvitationFunctionalStatus;
import co.edu.unicauca.community_service.dto.response.VisitorInvitationResponse;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.VisitorInvitationStatus;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository.CodeMaterialProjection;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository.MetadataProjection;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class VisitorInvitationQueryService {
    private static final String INVITATION_NOT_FOUND = "Invitación no encontrada";
    private static final String CODE_UNAVAILABLE = "El código de la invitación ya no está disponible.";
    private static final String CODE_RECOVERY_FAILED = "No fue posible recuperar el código de la invitación";

    private final IdentityClient identity;
    private final ResidentialComplexRepository complexes;
    private final MembershipRepository memberships;
    private final VisitorInvitationRepository invitations;
    private final VisitorInvitationTokenCipher cipher;
    private final VisitorInvitationTokenHasher hasher;
    private final Clock clock;

    public VisitorInvitationQueryService(IdentityClient identity,
            ResidentialComplexRepository complexes,
            MembershipRepository memberships,
            VisitorInvitationRepository invitations,
            VisitorInvitationTokenCipher cipher,
            VisitorInvitationTokenHasher hasher,
            Clock visitorInvitationClock) {
        this.identity = identity;
        this.complexes = complexes;
        this.memberships = memberships;
        this.invitations = invitations;
        this.cipher = cipher;
        this.hasher = hasher;
        this.clock = visitorInvitationClock;
    }

    public List<VisitorInvitationResponse> list(UUID complexId, String originalJwt) {
        UUID creatorUserId = authorizeCreator(complexId, originalJwt);
        LocalDate today = LocalDate.now(clock);
        return invitations.findAllMetadataByComplexAndCreator(complexId, creatorUserId).stream()
                .map(invitation -> toResponse(invitation, today))
                .toList();
    }

    public VisitorInvitationResponse detail(UUID complexId, UUID invitationId, String originalJwt) {
        UUID creatorUserId = authorizeCreator(complexId, originalJwt);
        MetadataProjection invitation = invitations.findMetadataByIdAndComplexAndCreator(
                        invitationId, complexId, creatorUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, INVITATION_NOT_FOUND));
        return toResponse(invitation, LocalDate.now(clock));
    }

    public VisitorInvitationCodeResponse code(UUID complexId, UUID invitationId, String originalJwt) {
        UUID creatorUserId = authorizeCreator(complexId, originalJwt);
        CodeMaterialProjection invitation = invitations.findCodeMaterialByIdAndComplexAndCreator(
                        invitationId, complexId, creatorUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, INVITATION_NOT_FOUND));

        if (invitation.getStatus() != VisitorInvitationStatus.ACTIVE
                || invitation.getVisitDate().isBefore(LocalDate.now(clock))) {
            throw new ApiException(HttpStatus.GONE, CODE_UNAVAILABLE);
        }

        try {
            String code = cipher.decrypt(invitation.getId(), invitation.getEncryptedToken(),
                    invitation.getEncryptionIv(), invitation.getEncryptionKeyVersion());
            if (!hasher.matches(code, invitation.getTokenHash())) {
                throw new IllegalStateException("Hash del token de visitante inválido");
            }
            return new VisitorInvitationCodeResponse(code);
        } catch (RuntimeException ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, CODE_RECOVERY_FAILED);
        }
    }

    private UUID authorizeCreator(UUID complexId, String originalJwt) {
        UUID creatorUserId = identity.currentUserId(originalJwt);
        if (!complexes.existsById(complexId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Conjunto no encontrado");
        }
        boolean allowedCreator = memberships.findByUserIdAndComplex_IdAndActiveTrue(creatorUserId, complexId)
                .map(membership -> membership.getRole() == MembershipRole.RESIDENT
                        || membership.getRole() == MembershipRole.ADMIN)
                .orElse(false);
        if (!allowedCreator) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Acceso denegado");
        }
        return creatorUserId;
    }

    private VisitorInvitationResponse toResponse(MetadataProjection invitation, LocalDate today) {
        return new VisitorInvitationResponse(
                invitation.getId(),
                invitation.getVisitorName(),
                invitation.getGuestCount(),
                invitation.getVisitDate(),
                deriveStatus(invitation.getStatus(), invitation.getVisitDate(), today),
                invitation.getCreatedAt(),
                invitation.getUsedAt());
    }

    static VisitorInvitationFunctionalStatus deriveStatus(
            VisitorInvitationStatus status, LocalDate visitDate, LocalDate today) {
        if (status == VisitorInvitationStatus.USED) {
            return VisitorInvitationFunctionalStatus.USED;
        }
        if (visitDate.isAfter(today)) {
            return VisitorInvitationFunctionalStatus.PROGRAMMED;
        }
        if (visitDate.isBefore(today)) {
            return VisitorInvitationFunctionalStatus.EXPIRED;
        }
        return VisitorInvitationFunctionalStatus.ACTIVE;
    }
}
