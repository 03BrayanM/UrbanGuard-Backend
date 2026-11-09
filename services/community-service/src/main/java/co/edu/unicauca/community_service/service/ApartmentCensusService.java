package co.edu.unicauca.community_service.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.response.ApartmentCensusResidentResponse;
import co.edu.unicauca.community_service.dto.response.ApartmentCensusUnitResponse;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.OwnerTenant;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.OwnerTenantRepository;
import co.edu.unicauca.community_service.repository.UnitRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ApartmentCensusService {

    private final UnitRepository units;
    private final MembershipRepository memberships;
    private final OwnerTenantRepository ownerTenants;
    private final IdentityClient identity;

    public ApartmentCensusService(
            UnitRepository units,
            MembershipRepository memberships,
            OwnerTenantRepository ownerTenants,
            IdentityClient identity) {
        this.units = units;
        this.memberships = memberships;
        this.ownerTenants = ownerTenants;
        this.identity = identity;
    }

    @Transactional(readOnly = true)
    public List<ApartmentCensusUnitResponse> list(UUID complexId, String estado) {
        Boolean active = parseActiveState(estado);
        List<Unit> complexUnits = units.findAllByComplex_IdOrderByIdentifier(complexId);
        Map<UUID, List<UUID>> residentIdsByUnit = new LinkedHashMap<>();
        Map<UUID, Boolean> membershipActiveByUserId = new LinkedHashMap<>();
        Map<UUID, UUID> membershipIdByUserId = new LinkedHashMap<>();
        Map<UUID, List<OwnerTenant>> censusResidentsByUnit = new LinkedHashMap<>();
        for (Unit unit : complexUnits) {
            residentIdsByUnit.put(unit.getId(), new ArrayList<>());
            censusResidentsByUnit.put(unit.getId(), new ArrayList<>());
        }

        // Residentes "ya asociados" (membresía RESIDENT con unidad): se listan
        // cuando el estado pedido no es solo owner_tenants. El filtro de estado
        // es igual al de owner_tenants: inactivos/todos incluyen como inactivas
        // a las membresías desactivadas, de modo que el ADMIN pueda reactivarlas
        // desde el censo sin perder el vínculo ni crear un registro nuevo.
        for (Membership membership : memberships.findAllWithUnitAnyStateByComplexIdAndRole(
                complexId, MembershipRole.RESIDENT)) {
            if (active != null && membership.isActive() != active) {
                continue;
            }
            UUID unitId = membership.getUnitReference().getId();
            List<UUID> residentIds = residentIdsByUnit.get(unitId);
            if (residentIds != null) {
                residentIds.add(membership.getUserId());
                membershipActiveByUserId.put(membership.getUserId(), membership.isActive());
                membershipIdByUserId.put(membership.getUserId(), membership.getId());
            }
        }

        List<OwnerTenant> residents = active == null
                ? ownerTenants.findAllByComplexId(complexId)
                : ownerTenants.findByComplexIdAndActive(complexId, active);
        for (OwnerTenant resident : residents) {
            List<OwnerTenant> unitResidents = censusResidentsByUnit.get(resident.getUnit().getId());
            if (unitResidents != null) {
                unitResidents.add(resident);
            }
        }

        Map<UUID, ApartmentCensusResidentResponse> residentDetails = residentIdsByUnit.values().stream()
                .flatMap(List::stream)
                .distinct()
                .collect(Collectors.toMap(
                        userId -> userId,
                        userId -> residentDetails(userId, membershipActiveByUserId, membershipIdByUserId)));

        return complexUnits.stream()
                .map(unit -> new ApartmentCensusUnitResponse(
                        unit.getId(),
                        unit.getIdentifier(),
                        residentsOfUnit(unit.getId(), residentIdsByUnit, residentDetails, censusResidentsByUnit)))
                .toList();
    }

    private List<ApartmentCensusResidentResponse> residentsOfUnit(
            UUID unitId,
            Map<UUID, List<UUID>> residentIdsByUnit,
            Map<UUID, ApartmentCensusResidentResponse> residentDetails,
            Map<UUID, List<OwnerTenant>> censusResidentsByUnit) {
        List<ApartmentCensusResidentResponse> residents = new ArrayList<>();
        residentIdsByUnit.get(unitId).stream()
                .distinct()
                .map(residentDetails::get)
                .forEach(residents::add);
        censusResidentsByUnit.get(unitId).stream()
                .map(resident -> new ApartmentCensusResidentResponse(
                        null,
                        resident.getId(),
                        null,
                        resident.getFullName(),
                        resident.getType(),
                        resident.isActive()))
                .forEach(residents::add);
        return residents;
    }

    private ApartmentCensusResidentResponse residentDetails(
            UUID userId,
            Map<UUID, Boolean> membershipActiveByUserId,
            Map<UUID, UUID> membershipIdByUserId) {
        IdentityClient.UserDetails user = identity.getUser(userId);
        String fullName = Stream.of(user.nombres(), user.apellidos())
                .filter(name -> name != null && !name.isBlank())
                .map(String::trim)
                .collect(Collectors.joining(" "));
        if (fullName.isBlank()) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Identidad no devolvió el nombre del residente");
        }
        return new ApartmentCensusResidentResponse(
                userId,
                null,
                membershipIdByUserId.get(userId),
                fullName,
                null,
                membershipActiveByUserId.getOrDefault(userId, true));
    }

    private Boolean parseActiveState(String estado) {
        if (estado == null || estado.isBlank() || "activos".equalsIgnoreCase(estado)) {
            return true;
        }
        return switch (estado.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "inactivos" -> false;
            case "todos" -> null;
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "Estado de censo inválido");
        };
    }
}
