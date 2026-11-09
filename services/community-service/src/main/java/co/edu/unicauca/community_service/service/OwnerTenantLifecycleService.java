package co.edu.unicauca.community_service.service;

import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.OwnerTenant;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.OwnerTenantRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Inactivación/reactivación lógica de un residente de un apartamento.
 *
 * Resuelve dos orígenes de registro con el mismo {@code residentId}:
 * <ol>
 *   <li>{@code owner_tenants}: desactivar/reactivar cambia la columna
 *       {@code active}; el registro, el documento y las unidades quedan.</li>
 *   <li>Membresía RESIDENT "ya asociada" a la unidad: se desactiva/activa la
 *       membresía del conjunto (sin tocar la cuenta Auth0 global) y se
 *       retira/restaura además su membership en la Auth0 Organization, porque
 *       su acceso a la app vive ahí. Mismo orden y semántica de reintento que
 *       la gestión de vigilantes:</li>
 * </ol>
 *
 * <p>Inactivar: persistir primero la membresía inactiva (las consultas de
 * autorización la rechazan de inmediato) y luego pedir a Identity Service que
 * la retire de la Organization; si Auth0 falla, el estado local queda inactivo,
 * se responde con error y reintentar es idempotente.</p>
 *
 * <p>Reactivar: agregar primero a la Organization (idempotente, con rol
 * RESIDENT) y solo entonces marcar la membresía activa; si la escritura local
 * falla, la autorización sigue denegada hasta reintentar.</p>
 */
@Service
public class OwnerTenantLifecycleService {

    private final OwnerTenantRepository residents;
    private final MembershipRepository memberships;
    private final IdentityClient identity;

    public OwnerTenantLifecycleService(
            OwnerTenantRepository residents,
            MembershipRepository memberships,
            IdentityClient identity) {
        this.residents = residents;
        this.memberships = memberships;
        this.identity = identity;
    }

    public void setActive(UUID complexId, UUID unitId, UUID residentId, boolean active) {
        OwnerTenant censusResident = residents.findByIdAndComplexIdAndUnitId(residentId, complexId, unitId)
                .orElse(null);
        if (censusResident != null) {
            censusResident.setActive(active);
            residents.save(censusResident);
            return;
        }
        Membership membership = memberships.findWithComplexAndUnitByIdAndComplexIdAndRole(
                        residentId, complexId, MembershipRole.RESIDENT)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Residente no encontrado"));
        if (membership.getUnitReference() == null || !unitId.equals(membership.getUnitReference().getId())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Residente no encontrado");
        }
        setMembershipActive(complexId, membership, active);
    }

    private void setMembershipActive(UUID complexId, Membership membership, boolean active) {
        String organizationId = membership.getComplex().getAuth0OrganizationId();
        if (organizationId == null || organizationId.isBlank()) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "El conjunto no tiene organización Auth0 asociada");
        }
        IdentityClient.UserDetails user = identity.getUser(membership.getUserId());
        if (active) {
            identity.addOrganizationMember(organizationId, user.userId(), "RESIDENT", true);
            membership.reactivate();
        } else {
            membership.deactivate();
            memberships.save(membership);
            identity.removeOrganizationMember(organizationId, user.userId());
            return;
        }
        memberships.save(membership);
    }
}
