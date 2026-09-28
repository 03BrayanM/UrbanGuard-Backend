package co.edu.unicauca.community_service.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class JoinRequestEntityTests {

    private static final UUID APPLICANT_ID = UUID.randomUUID();
    private static final UUID ADMIN_ID = UUID.randomUUID();

    private static JoinRequest pendingRequest(String name, String email) {
        ResidentialComplex complex = new ResidentialComplex(
                "Conjunto Test", "Calle 1 # 2-3", "Popayán", 10);
        return new JoinRequest(APPLICANT_ID, complex, new Unit(complex, "101"), name, email);
    }

    @Test
    void constructorShouldStartAsPendingWithSyncFlagsDisabled() {
        JoinRequest request = pendingRequest(null, null);

        assertThat(request.getId()).isNotNull();
        assertThat(request.getStatus()).isEqualTo(JoinRequestStatus.PENDING);
        assertThat(request.getUserId()).isEqualTo(APPLICANT_ID);
        assertThat(request.getApplicantName()).isNull();
        assertThat(request.getApplicantEmail()).isNull();
        assertThat(request.getCreatedAt()).isNotNull();
        assertThat(request.isRoleSyncPending()).isFalse();
        assertThat(request.isOrganizationSyncPending()).isFalse();
        assertThat(request.getRoleSyncError()).isNull();
    }

    @Test
    void approveShouldFlagBothSynchronizationsAsPending() {
        JoinRequest request = pendingRequest("Ana", "ana@example.com");

        request.approve(ADMIN_ID);

        assertThat(request.getStatus()).isEqualTo(JoinRequestStatus.APPROVED);
        assertThat(request.isRoleSyncPending()).isTrue();
        assertThat(request.isOrganizationSyncPending()).isTrue();
    }

    @Test
    void rejectShouldKeepSyncFlagsDisabledAndRecordTheReason() {
        JoinRequest request = pendingRequest("Ana", "ana@example.com");

        request.reject(ADMIN_ID, "Documentación incompleta");

        assertThat(request.getStatus()).isEqualTo(JoinRequestStatus.REJECTED);
        assertThat(request.isRoleSyncPending()).isFalse();
        assertThat(request.isOrganizationSyncPending()).isFalse();
    }

    @Test
    void approvingAnAlreadyResolvedRequestShouldThrow() {
        JoinRequest request = pendingRequest("Ana", "ana@example.com");
        request.approve(ADMIN_ID);

        assertThatThrownBy(() -> request.approve(ADMIN_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("La solicitud ya fue resuelta");
    }

    @Test
    void rejectingAnAlreadyRejectedRequestShouldThrow() {
        JoinRequest request = pendingRequest("Ana", "ana@example.com");
        request.reject(ADMIN_ID, "Documentación incompleta");

        assertThatThrownBy(() -> request.reject(ADMIN_ID, "otro motivo"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("La solicitud ya fue resuelta");
    }

    @Test
    void markRoleSynchronizedShouldClearThePendingFlagAndTheError() {
        JoinRequest request = pendingRequest("Ana", "ana@example.com");
        request.approve(ADMIN_ID);
        request.markRoleSyncFailure("fallo previo");

        request.markRoleSynchronized();

        assertThat(request.isRoleSyncPending()).isFalse();
        assertThat(request.getRoleSyncError()).isNull();
    }

    @Test
    void markRoleSyncFailureShouldTruncateTheErrorTo500Characters() {
        JoinRequest request = pendingRequest("Ana", "ana@example.com");
        request.approve(ADMIN_ID);

        request.markRoleSyncFailure("x".repeat(700));

        assertThat(request.isRoleSyncPending()).isTrue();
        assertThat(request.getRoleSyncError()).hasSize(500);
    }

    @Test
    void markRoleSyncFailureShouldFallBackToADefaultMessageWhenErrorIsNull() {
        JoinRequest request = pendingRequest("Ana", "ana@example.com");
        request.approve(ADMIN_ID);

        request.markRoleSyncFailure(null);

        assertThat(request.isRoleSyncPending()).isTrue();
        assertThat(request.getRoleSyncError()).isEqualTo("No fue posible sincronizar el rol");
    }
}
