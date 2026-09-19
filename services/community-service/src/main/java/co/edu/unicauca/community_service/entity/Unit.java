package co.edu.unicauca.community_service.entity;

import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "units", uniqueConstraints = @UniqueConstraint(
        name = "uq_units_complex_identifier", columnNames = {"complex_id", "normalized_identifier"}))
public class Unit {
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "complex_id", nullable = false)
    private ResidentialComplex complex;

    @Column(nullable = false, length = 80)
    private String identifier;

    @Column(name = "normalized_identifier", nullable = false, length = 80)
    private String normalizedIdentifier;

    protected Unit() {
    }

    public Unit(ResidentialComplex complex, String identifier) {
        this.id = UUID.randomUUID();
        this.complex = Objects.requireNonNull(complex, "El conjunto es obligatorio");
        this.identifier = Objects.requireNonNull(identifier, "La unidad es obligatoria").trim();
        this.normalizedIdentifier = this.identifier.toUpperCase(java.util.Locale.ROOT);
        if (this.identifier.isBlank()) {
            throw new IllegalArgumentException("La unidad es obligatoria");
        }
    }

    public UUID getId() { return id; }
    public ResidentialComplex getComplex() { return complex; }
    public String getIdentifier() { return identifier; }
}
