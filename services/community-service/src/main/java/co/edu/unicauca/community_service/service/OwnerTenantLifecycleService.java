package co.edu.unicauca.community_service.service;

import java.util.UUID;

import co.edu.unicauca.community_service.entity.OwnerTenant;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.OwnerTenantRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OwnerTenantLifecycleService {

    private final OwnerTenantRepository residents;

    public OwnerTenantLifecycleService(OwnerTenantRepository residents) {
        this.residents = residents;
    }

    @Transactional
    public void setActive(UUID complexId, UUID unitId, UUID residentId, boolean active) {
        OwnerTenant resident = residents.findByIdAndComplexIdAndUnitId(residentId, complexId, unitId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Residente no encontrado"));
        resident.setActive(active);
    }
}
