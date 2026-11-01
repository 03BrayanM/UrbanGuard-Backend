package co.edu.unicauca.community_service.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.response.ApartmentCensusResidentResponse;
import co.edu.unicauca.community_service.dto.response.ApartmentCensusUnitResponse;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.UnitRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ApartmentCensusService {

    private final UnitRepository units;
    private final MembershipRepository memberships;
    private final IdentityClient identity;

    public ApartmentCensusService(
            UnitRepository units, MembershipRepository memberships, IdentityClient identity) {
        this.units = units;
        this.memberships = memberships;
        this.identity = identity;
    }

    @Transactional(readOnly = true)
    public List<ApartmentCensusUnitResponse> list(UUID complexId) {
        List<Unit> complexUnits = units.findAllByComplex_IdOrderByIdentifier(complexId);
        Map<UUID, List<UUID>> residentIdsByUnit = new LinkedHashMap<>();
        for (Unit unit : complexUnits) {
            residentIdsByUnit.put(unit.getId(), new java.util.ArrayList<>());
        }

        for (Membership membership : memberships.findAllWithUnitByComplexIdAndRole(
                complexId, MembershipRole.RESIDENT)) {
            UUID unitId = membership.getUnitReference().getId();
            List<UUID> residentIds = residentIdsByUnit.get(unitId);
            if (residentIds != null) {
                residentIds.add(membership.getUserId());
            }
        }

        Map<UUID, ApartmentCensusResidentResponse> residentDetails = residentIdsByUnit.values().stream()
                .flatMap(List::stream)
                .distinct()
                .collect(Collectors.toMap(userId -> userId, this::residentDetails));

        return complexUnits.stream()
                .map(unit -> new ApartmentCensusUnitResponse(
                        unit.getId(),
                        unit.getIdentifier(),
                        residentIdsByUnit.get(unit.getId()).stream()
                                .distinct()
                                .map(residentDetails::get)
                                .toList()))
                .toList();
    }

    private ApartmentCensusResidentResponse residentDetails(UUID userId) {
        IdentityClient.UserDetails user = identity.getUser(userId);
        String fullName = java.util.stream.Stream.of(user.nombres(), user.apellidos())
                .filter(name -> name != null && !name.isBlank())
                .map(String::trim)
                .collect(Collectors.joining(" "));
        if (fullName.isBlank()) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Identidad no devolvió el nombre del residente");
        }
        return new ApartmentCensusResidentResponse(userId, fullName);
    }
}
