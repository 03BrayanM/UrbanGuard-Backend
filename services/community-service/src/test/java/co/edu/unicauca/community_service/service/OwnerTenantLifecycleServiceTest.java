package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.OwnerTenant;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.OwnerTenantRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class OwnerTenantLifecycleServiceTest {

    private final OwnerTenantRepository residents = mock(OwnerTenantRepository.class);
    private final MembershipRepository memberships = mock(MembershipRepository.class);
    private final IdentityClient identity = mock(IdentityClient.class);
    private final OwnerTenantLifecycleService service =
            new OwnerTenantLifecycleService(residents, memberships, identity);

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
        when(memberships.findWithComplexAndUnitByIdAndComplexIdAndRole(residentId, complexId,
                co.edu.unicauca.community_service.entity.MembershipRole.RESIDENT))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.setActive(complexId, unitId, residentId, false))
                .isInstanceOfSatisfying(ApiException.class,
                        exception -> assertThat(exception.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void synchronizesResidentMembershipWithAuth0InSafeOrder() {
        UUID complexId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        ResidentialComplex complex = new ResidentialComplex(
                complexId, "Conjunto", "Calle 1", "Popayán", 1, "org_residents");
        Unit unit = new Unit(complex, "301");
        Membership membership = new Membership(userId, complex, MembershipRole.RESIDENT, "301");
        membership.setUnitReference(unit);
        membership.deactivate();
        UUID unitId = unit.getId();
        UUID residentId = membership.getId();
        when(residents.findByIdAndComplexIdAndUnitId(residentId, complexId, unitId))
                .thenReturn(Optional.empty());
        when(memberships.findWithComplexAndUnitByIdAndComplexIdAndRole(
                residentId, complexId, MembershipRole.RESIDENT)).thenReturn(Optional.of(membership));
        when(identity.getUser(userId)).thenReturn(new IdentityClient.UserDetails(
                "auth0|resident", "resident@example.com", "Ana", "Pérez", null,
                true, null, null));

        service.setActive(complexId, unitId, residentId, false);
        service.setActive(complexId, unitId, residentId, true);

        var order = inOrder(memberships, identity);
        order.verify(memberships).findWithComplexAndUnitByIdAndComplexIdAndRole(
                residentId, complexId, MembershipRole.RESIDENT);
        order.verify(identity).getUser(userId);
        order.verify(memberships).save(membership);
        order.verify(identity).removeOrganizationMember("org_residents", "auth0|resident");
        order.verify(memberships).findWithComplexAndUnitByIdAndComplexIdAndRole(
                residentId, complexId, MembershipRole.RESIDENT);
        order.verify(identity).getUser(userId);
        order.verify(identity).addOrganizationMember(
                "org_residents", "auth0|resident", "RESIDENT", true);
        order.verify(memberships).save(membership);
        assertThat(membership.isActive()).isTrue();
    }
}
