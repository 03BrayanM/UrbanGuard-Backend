package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.OwnerTenant;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.OwnerTenantRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class OwnerTenantLifecycleServiceTest {

    private final OwnerTenantRepository residents = mock(OwnerTenantRepository.class);
    private final OwnerTenantLifecycleService service = new OwnerTenantLifecycleService(residents);

    @Test
    void setActiveChangesExistingRegistryWithoutReplacingIt() {
        UUID complexId = UUID.randomUUID();
        UUID unitId = UUID.randomUUID();
        UUID residentId = UUID.randomUUID();
        OwnerTenant resident = mock(OwnerTenant.class);
        when(residents.findByIdAndComplexIdAndUnitId(residentId, complexId, unitId))
                .thenReturn(Optional.of(resident));

        service.setActive(complexId, unitId, residentId, false);

        verify(resident).setActive(false);
    }

    @Test
    void rejectsResidentOutsideRequestedComplexOrUnit() {
        UUID complexId = UUID.randomUUID();
        UUID unitId = UUID.randomUUID();
        UUID residentId = UUID.randomUUID();
        when(residents.findByIdAndComplexIdAndUnitId(residentId, complexId, unitId))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.setActive(complexId, unitId, residentId, false))
                .isInstanceOfSatisfying(ApiException.class,
                        exception -> assertThat(exception.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }
}
