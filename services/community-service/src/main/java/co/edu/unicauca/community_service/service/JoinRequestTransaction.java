package co.edu.unicauca.community_service.service;

import java.util.UUID;

import co.edu.unicauca.community_service.entity.JoinRequest;
import co.edu.unicauca.community_service.entity.JoinRequestStatus;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.repository.JoinRequestRepository;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JoinRequestTransaction {
    private final JoinRequestRepository requests;
    private final MembershipRepository memberships;

    public JoinRequestTransaction(JoinRequestRepository requests, MembershipRepository memberships) {
        this.requests = requests;
        this.memberships = memberships;
    }

    @Transactional
    public JoinRequest approve(UUID requestId, UUID adminId) {
        JoinRequest request = requests.findByIdAndStatus(requestId, JoinRequestStatus.PENDING)
                .orElseThrow(() -> new IllegalStateException("La solicitud no existe o ya fue resuelta"));
        request.approve(adminId);
        Membership membership = new Membership(request.getUserId(), request.getComplex(),
                MembershipRole.RESIDENT, request.getUnit().getIdentifier());
        membership.setUnitReference(request.getUnit());
        memberships.saveAndFlush(membership);
        return requests.save(request);
    }

    @Transactional
    public JoinRequest reject(UUID requestId, UUID adminId, String reason) {
        JoinRequest request = requests.findByIdAndStatus(requestId, JoinRequestStatus.PENDING)
                .orElseThrow(() -> new IllegalStateException("La solicitud no existe o ya fue resuelta"));
        request.reject(adminId, reason);
        return requests.save(request);
    }
}
