package co.edu.unicauca.community_service.service;

import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.CreateComplexRequest;
import co.edu.unicauca.community_service.dto.response.CreateComplexResponse;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ComplexCreationTransaction {

    private final ResidentialComplexRepository complexes;
    private final MembershipRepository memberships;

    public ComplexCreationTransaction(ResidentialComplexRepository complexes, MembershipRepository memberships) {
        this.complexes = complexes;
        this.memberships = memberships;
    }

    @Transactional
    public CreateComplexResponse create(UUID userId, UUID complexId, String auth0OrganizationId,
            CreateComplexRequest request) {
        ResidentialComplex complex = complexes.save(new ResidentialComplex(
                complexId, request.name(), request.address(), request.city(),
                request.numberOfUnits(), auth0OrganizationId));
        Membership membership = memberships.save(new Membership(
                userId, complex, MembershipRole.ADMIN, null));
        memberships.flush();
        return new CreateComplexResponse(complex.getId(), membership.getId(), membership.getRole());
    }
}
