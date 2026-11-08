package co.edu.unicauca.community_service.service;

import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.CreateOwnerTenantRequest;
import co.edu.unicauca.community_service.dto.response.CreateOwnerTenantResponse;
import co.edu.unicauca.community_service.entity.OwnerTenant;
import co.edu.unicauca.community_service.entity.ResidentType;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.OwnerTenantRepository;
import co.edu.unicauca.community_service.repository.UnitRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OwnerTenantService {

    private static final String OWNER_ALREADY_EXISTS_MESSAGE =
            "La unidad ya tiene un propietario activo";
    private static final String DUPLICATE_DOCUMENT_MESSAGE =
            "Ya existe un residente con este documento y tipo en esta unidad";

    private final UnitRepository units;
    private final OwnerTenantRepository residents;

    public OwnerTenantService(UnitRepository units, OwnerTenantRepository residents) {
        this.units = units;
        this.residents = residents;
    }

    /**
     * Registra un residente censal y lo asocia a una unidad del conjunto.
     *
     * <p>La unidad se bloquea durante la transacción para que dos altas
     * concurrentes no puedan pasar a la vez las comprobaciones de propietario
     * único o documento duplicado.
     */
    @Transactional
    public CreateOwnerTenantResponse create(
            UUID complexId, UUID unitId, CreateOwnerTenantRequest request) {
        Unit unit = units.findByIdAndComplex_IdForUpdate(unitId, complexId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Unidad no encontrada"));

        validateUniqueness(unitId, request);

        OwnerTenant resident = new OwnerTenant(
                unit.getComplex(),
                unit,
                request.type(),
                request.nombres(),
                request.apellidos(),
                request.documento(),
                request.email(),
                request.telefono());

        try {
            residents.saveAndFlush(resident);
        } catch (DataIntegrityViolationException ex) {
            throw new ApiException(HttpStatus.CONFLICT, DUPLICATE_DOCUMENT_MESSAGE);
        }

        return new CreateOwnerTenantResponse(
                resident.getId(),
                unit.getId(),
                unit.getIdentifier(),
                resident.getType(),
                resident.getFullName());
    }

    private void validateUniqueness(UUID unitId, CreateOwnerTenantRequest request) {
        if (request.type() == ResidentType.OWNER
                && residents.existsByUnit_IdAndTypeAndActiveTrue(unitId, ResidentType.OWNER)) {
            throw new ApiException(HttpStatus.CONFLICT, OWNER_ALREADY_EXISTS_MESSAGE);
        }
        if (residents.existsByUnit_IdAndDocumentoAndTypeAndActiveTrue(
                unitId, request.documento(), request.type())) {
            throw new ApiException(HttpStatus.CONFLICT, DUPLICATE_DOCUMENT_MESSAGE);
        }
    }
}
