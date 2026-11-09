package co.edu.unicauca.community_service.service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.entity.VisitorInvitation;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VisitorInvitationTransaction {
    private final ResidentialComplexRepository complexes;
    private final MembershipRepository memberships;
    private final VisitorInvitationRepository invitations;

    public VisitorInvitationTransaction(ResidentialComplexRepository complexes,
            MembershipRepository memberships, VisitorInvitationRepository invitations) {
        this.complexes = complexes;
        this.memberships = memberships;
        this.invitations = invitations;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public VisitorInvitation create(UUID invitationId, UUID creatorUserId, UUID complexId,
            String visitorName, Integer guestCount, LocalDate visitDate, String tokenHash,
            byte[] encryptedToken, byte[] encryptionIv, Integer encryptionKeyVersion, Instant createdAt) {
        ResidentialComplex complex = complexes.findById(complexId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Conjunto no encontrado"));
        boolean allowedCreator = memberships.findByUserIdAndComplex_IdAndActiveTrue(creatorUserId, complexId)
                .map(membership -> membership.getRole() == MembershipRole.RESIDENT
                        || membership.getRole() == MembershipRole.ADMIN)
                .orElse(false);
        if (!allowedCreator) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Acceso denegado");
        }

        VisitorInvitation invitation = new VisitorInvitation(invitationId, complex, creatorUserId,
                visitorName, guestCount, visitDate, tokenHash, encryptedToken, encryptionIv,
                encryptionKeyVersion, createdAt);
        invitations.saveAndFlush(invitation);
        return invitation;
    }
}
