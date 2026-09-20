package co.edu.unicauca.community_service.service;

import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.CreateComplexRequest;
import co.edu.unicauca.community_service.dto.response.CreateComplexResponse;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.repository.UnitRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ComplexCreationTransaction {

    private final ResidentialComplexRepository complexes;
    private final MembershipRepository memberships;
    private final UnitRepository units;

    public ComplexCreationTransaction(ResidentialComplexRepository complexes, MembershipRepository memberships,
            UnitRepository units) {
        this.complexes = complexes;
        this.memberships = memberships;
        this.units = units;
    }

    @Transactional
    public CreateComplexResponse create(UUID userId, UUID complexId, String auth0OrganizationId,
            CreateComplexRequest request) {
        ResidentialComplex complex = complexes.save(new ResidentialComplex(
                complexId, request.name(), request.address(), request.city(),
                request.numberOfUnits(), auth0OrganizationId));
        for (int i = 1; i <= request.numberOfUnits(); i++) {
            units.save(new Unit(complex, String.valueOf(i)));
        }
        Membership membership = memberships.save(new Membership(
                userId, complex, MembershipRole.ADMIN, null));
        memberships.flush();
        return new CreateComplexResponse(complex.getId(), membership.getId(), membership.getRole());
    }
}
