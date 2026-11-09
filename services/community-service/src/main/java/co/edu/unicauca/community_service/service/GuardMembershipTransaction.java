package co.edu.unicauca.community_service.service;

import java.util.UUID;

import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GuardMembershipTransaction {

    private final MembershipRepository memberships;

    public GuardMembershipTransaction(MembershipRepository memberships) {
        this.memberships = memberships;
    }

    @Transactional(readOnly = true)
    public GuardMembershipSnapshot find(UUID complexId, UUID membershipId) {
        return snapshot(membership(complexId, membershipId));
    }

    @Transactional
    public GuardMembershipSnapshot deactivate(UUID complexId, UUID membershipId) {
        Membership membership = membership(complexId, membershipId);
        membership.deactivate();
        memberships.flush();
        return snapshot(membership);
    }

    @Transactional
    public GuardMembershipSnapshot reactivate(UUID complexId, UUID membershipId) {
        Membership membership = membership(complexId, membershipId);
        membership.reactivate();
        memberships.flush();
        return snapshot(membership);
    }

    private Membership membership(UUID complexId, UUID membershipId) {
        return memberships.findWithComplexByIdAndComplexIdAndRole(
                        membershipId, complexId, MembershipRole.GUARD)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Vigilante no encontrado"));
    }

    private static GuardMembershipSnapshot snapshot(Membership membership) {
        return new GuardMembershipSnapshot(
                membership.getId(),
                membership.getUserId(),
                membership.getComplex().getAuth0OrganizationId());
    }
}
