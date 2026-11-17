package co.edu.unicauca.community_service.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "join_requests")
public class JoinRequest {
    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "complex_id", nullable = false)
    private ResidentialComplex complex;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "unit_id", nullable = false)
    private Unit unit;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "join_code_id")
    private JoinCode joinCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private JoinRequestStatus status;

    @Column(name = "applicant_name", length = 150)
    private String applicantName;

    @Column(name = "applicant_email", length = 255)
    private String applicantEmail;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "resolved_by")
    private UUID resolvedBy;

    @Column(name = "rejection_reason", length = 500)
    private String rejectionReason;

    @Column(name = "role_sync_pending", nullable = false)
    private boolean roleSyncPending;

    @Column(name = "role_sync_error", length = 500)
    private String roleSyncError;

    @Column(name = "organization_sync_pending", nullable = false)
    private boolean organizationSyncPending;

    @Column(name = "organization_sync_error", length = 500)
    private String organizationSyncError;

    protected JoinRequest() {
    }

    public JoinRequest(UUID userId, ResidentialComplex complex, Unit unit) {
        this(userId, complex, unit, null, null, null);
    }

    public JoinRequest(UUID userId, ResidentialComplex complex, Unit unit,
            String applicantName, String applicantEmail) {
        this(userId, complex, unit, null, applicantName, applicantEmail);
    }

    public JoinRequest(UUID userId, ResidentialComplex complex, Unit unit, JoinCode joinCode,
            String applicantName, String applicantEmail) {
        this.id = UUID.randomUUID();
        this.userId = userId;
        this.complex = complex;
        this.unit = unit;
        this.joinCode = joinCode;
        this.applicantName = applicantName;
        this.applicantEmail = applicantEmail;
        this.status = JoinRequestStatus.PENDING;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public ResidentialComplex getComplex() { return complex; }
    public Unit getUnit() { return unit; }
    public JoinCode getJoinCode() { return joinCode; }
    public String getApplicantName() { return applicantName; }
    public String getApplicantEmail() { return applicantEmail; }
    public JoinRequestStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public boolean isRoleSyncPending() { return roleSyncPending; }
    public String getRoleSyncError() { return roleSyncError; }
    public boolean isOrganizationSyncPending() { return organizationSyncPending; }

    public void approve(UUID adminId) {
        ensurePending();
        status = JoinRequestStatus.APPROVED;
        resolvedAt = Instant.now();
        resolvedBy = adminId;
        roleSyncPending = true;
        organizationSyncPending = true;
    }

    public void reject(UUID adminId, String reason) {
        ensurePending();
        status = JoinRequestStatus.REJECTED;
        resolvedAt = Instant.now();
        resolvedBy = adminId;
        rejectionReason = reason;
    }

    public void markRoleSynchronized() {
        roleSyncPending = false;
        roleSyncError = null;
    }

    public void markOrganizationSynchronized() {
        organizationSyncPending = false;
        organizationSyncError = null;
    }

    public void markOrganizationSyncFailure(String error) {
        organizationSyncPending = true;
        organizationSyncError = error == null ? "No fue posible agregar el usuario a la organización"
                : error.substring(0, Math.min(500, error.length()));
    }

    public void markRoleSyncFailure(String error) {
        roleSyncPending = true;
        roleSyncError = error == null ? "No fue posible sincronizar el rol" : error.substring(0, Math.min(500, error.length()));
    }

    private void ensurePending() {
        if (status != JoinRequestStatus.PENDING) {
            throw new IllegalStateException("La solicitud ya fue resuelta");
        }
    }
}
