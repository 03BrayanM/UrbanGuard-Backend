package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class GuardManagementServiceTest {

    private static final UUID COMPLEX_ID = UUID.randomUUID();
    private static final UUID MEMBERSHIP_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final String ORGANIZATION_ID = "org_complex";
    private static final String BEARER = "Bearer token";

    private final MembershipRepository memberships = mock(MembershipRepository.class);
    private final GuardMembershipTransaction transactions = mock(GuardMembershipTransaction.class);
    private final IdentityClient identity = mock(IdentityClient.class);
    private final PqrsAdminAccess adminAccess = mock(PqrsAdminAccess.class);
    private final GuardManagementService service =
            new GuardManagementService(memberships, transactions, identity, adminAccess);

    @BeforeEach
    void authorizeAdmin() {
        when(adminAccess.requireAdmin(COMPLEX_ID, BEARER)).thenReturn(UUID.randomUUID());
    }

    @Test
    void listDefaultsToActiveMemberships() {
        Membership guard = mock(Membership.class);
        when(guard.getId()).thenReturn(MEMBERSHIP_ID);
        when(guard.getUserId()).thenReturn(USER_ID);
        when(guard.isActive()).thenReturn(true);
        when(memberships.findAllByComplex_IdAndRoleAndActiveOrderById(
                COMPLEX_ID, MembershipRole.GUARD, true)).thenReturn(List.of(guard));
        when(identity.getUser(USER_ID)).thenReturn(userDetails());

        var result = service.list(COMPLEX_ID, null, BEARER);

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().active()).isTrue();
        verify(memberships).findAllByComplex_IdAndRoleAndActiveOrderById(
                COMPLEX_ID, MembershipRole.GUARD, true);
    }

    @Test
    void deactivateRevokesOnlyTheOrganizationMembership() {
        when(transactions.deactivate(COMPLEX_ID, MEMBERSHIP_ID))
                .thenReturn(snapshot());
        when(identity.getUser(USER_ID)).thenReturn(userDetails());

        service.deactivate(COMPLEX_ID, MEMBERSHIP_ID, BEARER);

        verify(identity).removeOrganizationMember(ORGANIZATION_ID, "auth0|guard");
        verify(identity, never()).deactivateUser(USER_ID);
    }

    @Test
    void reactivateAddsGuardRoleBeforeActivatingLocalMembership() {
        when(transactions.find(COMPLEX_ID, MEMBERSHIP_ID)).thenReturn(snapshot());
        when(identity.getUser(USER_ID)).thenReturn(userDetails());

        service.reactivate(COMPLEX_ID, MEMBERSHIP_ID, BEARER);

        var order = inOrder(identity, transactions);
        order.verify(identity).addOrganizationMember(ORGANIZATION_ID, "auth0|guard", "GUARD", true);
        order.verify(transactions).reactivate(COMPLEX_ID, MEMBERSHIP_ID);
    }

    @Test
    void reactivateDoesNotEnableLocalMembershipWhenIdentityFails() {
        when(transactions.find(COMPLEX_ID, MEMBERSHIP_ID)).thenReturn(snapshot());
        when(identity.getUser(USER_ID)).thenThrow(
                new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Identity unavailable"));

        assertThatThrownBy(() -> service.reactivate(COMPLEX_ID, MEMBERSHIP_ID, BEARER))
                .isInstanceOf(ApiException.class);

        verify(transactions, never()).reactivate(COMPLEX_ID, MEMBERSHIP_ID);
    }

    private static GuardMembershipSnapshot snapshot() {
        return new GuardMembershipSnapshot(MEMBERSHIP_ID, USER_ID, ORGANIZATION_ID);
    }

    private static IdentityClient.UserDetails userDetails() {
        return new IdentityClient.UserDetails(
                "auth0|guard", "guard@example.com", "Ana", "Guard", "3000000000",
                true, null, null);
    }
}
