package co.edu.unicauca.community_service.service;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.UpdateUnitRequest;
import co.edu.unicauca.community_service.dto.response.CreateUnitResponse;
import co.edu.unicauca.community_service.dto.response.UpdateUnitResponse;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.UnitRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UnitService {

    private static final String DUPLICATE_IDENTIFIER_MESSAGE =
            "La unidad ya existe en este conjunto";

    private final ResidentialComplexRepository complexes;
    private final UnitRepository units;
    private final MembershipRepository memberships;

    public UnitService(ResidentialComplexRepository complexes, UnitRepository units,
            MembershipRepository memberships) {
        this.complexes = complexes;
        this.units = units;
        this.memberships = memberships;
    }

    @Transactional
    public CreateUnitResponse create(UUID complexId) {
        ResidentialComplex complex = complexes.findByIdForUpdate(complexId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Conjunto no encontrado"));
        Unit unit = units.saveAndFlush(new Unit(complex, nextIdentifier(complexId)));
        int numberOfUnits = Math.toIntExact(units.countByComplex_Id(complexId));
        complex.updateNumberOfUnits(numberOfUnits);
        return new CreateUnitResponse(unit.getId(), unit.getIdentifier(), numberOfUnits);
    }

    @Transactional
    public UpdateUnitResponse rename(UUID complexId, UUID unitId, UpdateUnitRequest request) {
        Unit unit = units.findByIdAndComplex_Id(unitId, complexId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Unidad no encontrada"));

        String normalizedIdentifier;
        try {
            normalizedIdentifier = Unit.normalizeIdentifier(request.identifier());
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ex.getMessage());
        }

        units.findByComplex_IdAndNormalizedIdentifier(complexId, normalizedIdentifier)
                .filter(existing -> !existing.getId().equals(unitId))
                .ifPresent(existing -> {
                    throw duplicateIdentifier();
                });

        unit.rename(request.identifier());
        try {
            units.saveAndFlush(unit);
        } catch (DataIntegrityViolationException ex) {
            throw duplicateIdentifier();
        }

        memberships.updateUnitTextByUnitReferenceId(unitId, unit.getIdentifier());
        return new UpdateUnitResponse(unit.getId(), unit.getIdentifier());
    }

    private ApiException duplicateIdentifier() {
        return new ApiException(HttpStatus.CONFLICT, DUPLICATE_IDENTIFIER_MESSAGE);
    }

    private String nextIdentifier(UUID complexId) {
        BigDecimal maxIdentifier = units.findMaxNumericIdentifier(complexId);
        if (maxIdentifier == null) {
            return "1";
        }
        return maxIdentifier.toBigIntegerExact().add(BigInteger.ONE).toString();
    }
}
