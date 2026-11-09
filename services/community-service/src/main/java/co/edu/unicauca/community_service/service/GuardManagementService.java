package co.edu.unicauca.community_service.service;

import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.response.GuardMembershipResponse;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class GuardManagementService {

    private final MembershipRepository memberships;
    private final GuardMembershipTransaction transactions;
    private final IdentityClient identity;
    private final PqrsAdminAccess adminAccess;

    public GuardManagementService(
            MembershipRepository memberships,
            GuardMembershipTransaction transactions,
            IdentityClient identity,
            PqrsAdminAccess adminAccess) {
        this.memberships = memberships;
        this.transactions = transactions;
        this.identity = identity;
        this.adminAccess = adminAccess;
    }

    public List<GuardMembershipResponse> list(UUID complexId, String estado, String bearer) {
        adminAccess.requireAdmin(complexId, bearer);
        Boolean active = parseActiveState(estado);
        List<Membership> guards = active == null
                ? memberships.findAllByComplex_IdAndRoleOrderById(complexId, MembershipRole.GUARD)
                : memberships.findAllByComplex_IdAndRoleAndActiveOrderById(
                        complexId, MembershipRole.GUARD, active);
        return guards.stream().map(this::response).toList();
    }

    public void deactivate(UUID complexId, UUID membershipId, String bearer) {
        adminAccess.requireAdmin(complexId, bearer);
        GuardMembershipSnapshot snapshot = transactions.deactivate(complexId, membershipId);
        requireOrganization(snapshot.organizationId());
        IdentityClient.UserDetails user = identity.getUser(snapshot.userId());
        identity.removeOrganizationMember(snapshot.organizationId(), user.userId());
    }

    public void reactivate(UUID complexId, UUID membershipId, String bearer) {
        adminAccess.requireAdmin(complexId, bearer);
        GuardMembershipSnapshot snapshot = transactions.find(complexId, membershipId);
        requireOrganization(snapshot.organizationId());
        IdentityClient.UserDetails user = identity.getUser(snapshot.userId());
        identity.addOrganizationMember(snapshot.organizationId(), user.userId(), "GUARD", true);
        transactions.reactivate(complexId, membershipId);
    }

    private GuardMembershipResponse response(Membership membership) {
        IdentityClient.UserDetails user = identity.getUser(membership.getUserId());
        String nombres = user.nombres();
        String apellidos = user.apellidos();
        if ((nombres == null || nombres.isBlank()) && (apellidos == null || apellidos.isBlank())) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Identidad no devolvió el nombre del vigilante");
        }
        return new GuardMembershipResponse(
                membership.getId(),
                membership.getUserId(),
                user.email(),
                nombres,
                apellidos,
                membership.isActive());
    }

    private static void requireOrganization(String organizationId) {
        if (organizationId == null || organizationId.isBlank()) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "El conjunto no tiene organización Auth0 asociada");
        }
    }

    private static Boolean parseActiveState(String estado) {
        if (estado == null || estado.isBlank() || "activos".equalsIgnoreCase(estado)) {
            return true;
        }
        return switch (estado.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "inactivos" -> false;
            case "todos" -> null;
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "Estado de vigilantes inválido");
        };
    }
}
