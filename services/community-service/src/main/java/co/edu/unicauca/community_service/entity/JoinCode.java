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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "join_codes")
public class JoinCode {
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "complex_id", nullable = false)
    private ResidentialComplex complex;

    @Column(name = "code_hash", nullable = false, length = 64, unique = true, columnDefinition = "char(64)")
    @JdbcTypeCode(SqlTypes.CHAR)
    private String codeHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private JoinCodeStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected JoinCode() {
    }

    public JoinCode(ResidentialComplex complex, String codeHash, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.complex = complex;
        this.codeHash = codeHash;
        this.status = JoinCodeStatus.ACTIVE;
        this.createdAt = createdAt;
        this.expiresAt = createdAt.plusSeconds(30 * 60);
    }

    public void revoke(Instant now) {
        this.status = JoinCodeStatus.REVOKED;
        this.revokedAt = now;
    }

    public boolean isValidAt(Instant now) {
        return status == JoinCodeStatus.ACTIVE && now.isBefore(expiresAt);
    }

    public UUID getId() { return id; }
    public ResidentialComplex getComplex() { return complex; }
    public String getCodeHash() { return codeHash; }
    public JoinCodeStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getRevokedAt() { return revokedAt; }
}
