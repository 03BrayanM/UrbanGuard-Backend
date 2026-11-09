package co.edu.unicauca.community_service.service;

import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.response.ComplexSummaryResponse;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import org.springframework.stereotype.Service;

@Service
public class ComplexListingService {

    private final IdentityClient identityClient;
    private final MembershipRepository memberships;

    public ComplexListingService(IdentityClient identityClient, MembershipRepository memberships) {
        this.identityClient = identityClient;
        this.memberships = memberships;
    }

    public List<ComplexSummaryResponse> list(String originalJwt) {
        UUID userId = identityClient.currentUserId(originalJwt);
        return memberships.findAllActiveWithComplexByUserId(userId).stream()
                .map(this::toResponse)
                .toList();
    }

    private ComplexSummaryResponse toResponse(Membership membership) {
        ResidentialComplex complex = membership.getComplex();
        return new ComplexSummaryResponse(
                complex.getId(),
                complex.getName(),
                complex.getAddress(),
                complex.getCity(),
                complex.getNumberOfUnits(),
                membership.getRole(),
                membership.getUnit());
    }
}
