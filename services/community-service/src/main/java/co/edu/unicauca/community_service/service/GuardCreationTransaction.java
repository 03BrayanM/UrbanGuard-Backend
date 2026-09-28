package co.edu.unicauca.community_service.service;

import java.util.UUID;

import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Frontera transaccional de la membresía GUARD (escritura local aislada). */
@Service
public class GuardCreationTransaction {

    private final ResidentialComplexRepository complexes;
    private final MembershipRepository memberships;

    public GuardCreationTransaction(ResidentialComplexRepository complexes, MembershipRepository memberships) {
        this.complexes = complexes;
        this.memberships = memberships;
    }

    @Transactional
    public Membership create(UUID guardPublicId, UUID complexId) {
        ResidentialComplex complex = complexes.findById(complexId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Conjunto no encontrado"));

        if (memberships.findByUserIdAndComplex_Id(guardPublicId, complexId).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "El vigilante ya es personal de este conjunto");
        }

        Membership membership = memberships.save(new Membership(
                guardPublicId, complex, MembershipRole.GUARD, null));
        memberships.flush();
        return membership;
    }
}
