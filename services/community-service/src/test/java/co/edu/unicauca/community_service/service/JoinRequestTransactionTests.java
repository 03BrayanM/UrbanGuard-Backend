package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.JoinRequest;
import co.edu.unicauca.community_service.entity.JoinRequestStatus;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.repository.JoinRequestRepository;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class JoinRequestTransactionTests {

    private static final UUID REQUEST_ID = UUID.randomUUID();
    private static final UUID APPLICANT_ID = UUID.randomUUID();
    private static final UUID ADMIN_ID = UUID.randomUUID();

    @Mock
    private JoinRequestRepository requests;
    @Mock
    private MembershipRepository memberships;

    private JoinRequestTransaction transaction;
    private ResidentialComplex complex;
    private Unit unit;

    @BeforeEach
    void setUp() {
        transaction = new JoinRequestTransaction(requests, memberships);
        complex = new ResidentialComplex("Conjunto Test", "Calle 1 # 2-3", "Popayán", 10);
        unit = new Unit(complex, "101");
    }

    @Test
    void approveShouldApproveTheRequestAndCreateAResidentMembership() {
        JoinRequest pending = new JoinRequest(APPLICANT_ID, complex, unit);
        when(requests.findByIdAndStatus(REQUEST_ID, JoinRequestStatus.PENDING)).thenReturn(Optional.of(pending));
        when(requests.save(any(JoinRequest.class))).thenAnswer(i -> i.getArgument(0));

        JoinRequest result = transaction.approve(REQUEST_ID, ADMIN_ID);

        assertThat(result.getStatus()).isEqualTo(JoinRequestStatus.APPROVED);
        assertThat(result.isRoleSyncPending()).isTrue();
        assertThat(result.isOrganizationSyncPending()).isTrue();

        ArgumentCaptor<Membership> captor = ArgumentCaptor.forClass(Membership.class);
        verify(memberships).saveAndFlush(captor.capture());
        Membership created = captor.getValue();
        assertThat(created.getUserId()).isEqualTo(APPLICANT_ID);
        assertThat(created.getRole()).isEqualTo(MembershipRole.RESIDENT);
        assertThat(created.getUnit()).isEqualTo("101");
        assertThat(created.getUnitReference()).isSameAs(unit);
    }

    @Test
    void approveShouldFailWhenTheRequestIsMissingOrAlreadyResolved() {
        when(requests.findByIdAndStatus(REQUEST_ID, JoinRequestStatus.PENDING)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transaction.approve(REQUEST_ID, ADMIN_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("La solicitud no existe o ya fue resuelta");
        verify(memberships, never()).saveAndFlush(any());
    }

    @Test
    void rejectShouldMarkTheRequestAsRejectedWithoutCreatingMembership() {
        JoinRequest pending = new JoinRequest(APPLICANT_ID, complex, unit);
        when(requests.findByIdAndStatus(REQUEST_ID, JoinRequestStatus.PENDING)).thenReturn(Optional.of(pending));
        when(requests.save(any(JoinRequest.class))).thenAnswer(i -> i.getArgument(0));

        JoinRequest result = transaction.reject(REQUEST_ID, ADMIN_ID, "Documentación incompleta");

        assertThat(result.getStatus()).isEqualTo(JoinRequestStatus.REJECTED);
        assertThat(result.isRoleSyncPending()).isFalse();
        assertThat(result.isOrganizationSyncPending()).isFalse();
        verify(memberships, never()).saveAndFlush(any());
    }

    @Test
    void rejectShouldFailWhenTheRequestIsMissingOrAlreadyResolved() {
        when(requests.findByIdAndStatus(REQUEST_ID, JoinRequestStatus.PENDING)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transaction.reject(REQUEST_ID, ADMIN_ID, "motivo"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("La solicitud no existe o ya fue resuelta");
    }
}
