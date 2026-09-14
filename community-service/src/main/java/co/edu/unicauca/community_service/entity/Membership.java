package co.edu.unicauca.community_service.entity;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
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

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "membership_roles", joinColumns = @JoinColumn(name = "membership_id"))
    @Column(name = "role", nullable = false, length = 32)
    @Enumerated(EnumType.STRING)
    private Set<MembershipRole> roles = new HashSet<>();

    protected Membership() {
    }

    public Membership(UUID userId, ResidentialComplex complex, Set<MembershipRole> roles) {
        if (roles == null || roles.isEmpty()) {
            throw new IllegalArgumentException("La membresía requiere al menos un rol");
        }
        this.id = UUID.randomUUID();
        this.userId = userId;
        this.complex = complex;
        this.roles.addAll(roles);
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public Set<MembershipRole> getRoles() {
        return Set.copyOf(roles);
    }
}
