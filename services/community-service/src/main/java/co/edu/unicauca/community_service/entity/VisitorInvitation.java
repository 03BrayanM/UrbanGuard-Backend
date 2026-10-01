package co.edu.unicauca.community_service.entity;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Objects;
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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "visitor_invitations")
public class VisitorInvitation {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "complex_id", nullable = false)
    private ResidentialComplex complex;

    @Column(name = "creator_user_id", nullable = false)
    private UUID creatorUserId;

    @Column(name = "visitor_name", nullable = false, length = 150)
    private String visitorName;

    @Column(name = "guest_count", nullable = false)
    private Integer guestCount;

    @Column(name = "visit_date", nullable = false)
    private LocalDate visitDate;

    @Column(name = "token_hash", nullable = false, length = 64, unique = true, columnDefinition = "char(64)")
    @JdbcTypeCode(SqlTypes.CHAR)
    private String tokenHash;

    @Column(name = "encrypted_token", nullable = false, columnDefinition = "bytea")
    @JdbcTypeCode(SqlTypes.VARBINARY)
    private byte[] encryptedToken;

    @Column(name = "encryption_iv", nullable = false, columnDefinition = "bytea")
    @JdbcTypeCode(SqlTypes.VARBINARY)
    private byte[] encryptionIv;

    @Column(name = "encryption_key_version", nullable = false)
    private Integer encryptionKeyVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private VisitorInvitationStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "used_at")
    private Instant usedAt;

    protected VisitorInvitation() {
    }

    public VisitorInvitation(UUID id, ResidentialComplex complex, UUID creatorUserId,
            String visitorName, Integer guestCount, LocalDate visitDate, String tokenHash,
            byte[] encryptedToken, byte[] encryptionIv, Integer encryptionKeyVersion, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "El id es obligatorio");
        this.complex = Objects.requireNonNull(complex, "El conjunto es obligatorio");
        this.creatorUserId = Objects.requireNonNull(creatorUserId, "El creador es obligatorio");
        this.visitorName = Objects.requireNonNull(visitorName, "El nombre del visitante es obligatorio");
        this.guestCount = Objects.requireNonNull(guestCount, "La cantidad de invitados es obligatoria");
        this.visitDate = Objects.requireNonNull(visitDate, "La fecha de visita es obligatoria");
        this.tokenHash = Objects.requireNonNull(tokenHash, "El hash del token es obligatorio");
        this.encryptedToken = copyRequired(encryptedToken, "El token cifrado es obligatorio");
        this.encryptionIv = copyRequired(encryptionIv, "El IV es obligatorio");
        this.encryptionKeyVersion = Objects.requireNonNull(encryptionKeyVersion, "La versión de clave es obligatoria");
        this.status = VisitorInvitationStatus.ACTIVE;
        this.createdAt = Objects.requireNonNull(createdAt, "La fecha de creación es obligatoria");
        this.usedAt = null;
    }

    private static byte[] copyRequired(byte[] value, String message) {
        return Arrays.copyOf(Objects.requireNonNull(value, message), value.length);
    }

    public UUID getId() { return id; }
    public ResidentialComplex getComplex() { return complex; }
    public UUID getCreatorUserId() { return creatorUserId; }
    public String getVisitorName() { return visitorName; }
    public Integer getGuestCount() { return guestCount; }
    public LocalDate getVisitDate() { return visitDate; }
    public String getTokenHash() { return tokenHash; }
    public byte[] getEncryptedToken() { return Arrays.copyOf(encryptedToken, encryptedToken.length); }
    public byte[] getEncryptionIv() { return Arrays.copyOf(encryptionIv, encryptionIv.length); }
    public Integer getEncryptionKeyVersion() { return encryptionKeyVersion; }
    public VisitorInvitationStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUsedAt() { return usedAt; }
}
