package co.edu.unicauca.community_service.entity;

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
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "memberships", uniqueConstraints = @UniqueConstraint(
        name = "uq_membership_user_complex", columnNames = {"user_id", "complex_id"}))
public class Membership {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "complex_id", nullable = false)
    private ResidentialComplex complex;

    @Column(name = "role", nullable = false, length = 32)
    @Enumerated(EnumType.STRING)
    private MembershipRole role;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "unit", columnDefinition = "TEXT")
    private String unit;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "unit_id")
    private Unit unitReference;

    protected Membership() {
    }

    public Membership(UUID userId, ResidentialComplex complex, MembershipRole role, String unit) {
        if (role == null) {
            throw new IllegalArgumentException("La membresía requiere un rol");
        }
        if (role == MembershipRole.RESIDENT && (unit == null || unit.isBlank())) {
            throw new IllegalArgumentException("La membresía RESIDENT requiere una unidad");
        }
        this.id = UUID.randomUUID();
        this.userId = Objects.requireNonNull(userId, "El usuario es obligatorio");
        this.complex = Objects.requireNonNull(complex, "El conjunto es obligatorio");
        this.role = role;
        this.unit = unit;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public ResidentialComplex getComplex() {
        return complex;
    }

    public MembershipRole getRole() {
        return role;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public void deactivate() {
        active = false;
    }

    public void reactivate() {
        active = true;
    }

    public String getUnit() {
        return unit;
    }

    public Unit getUnitReference() {
        return unitReference;
    }

    public void setUnitReference(Unit unitReference) {
        this.unitReference = unitReference;
        this.unit = unitReference == null ? null : unitReference.getIdentifier();
    }
}
