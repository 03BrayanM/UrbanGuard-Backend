package co.edu.unicauca.community_service.entity;

import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Registro censal de un propietario o arrendatario (HU-008).
 *
 * <p>No representa una cuenta de acceso: no tiene {@code user_id} ni se crea
 * nada en identity-service. Es una entidad separada de {@link Membership}
 * porque el censo y los permisos de acceso tienen ciclos de vida distintos.
 */
@Entity
@Table(name = "owner_tenants")
public class OwnerTenant {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "complex_id", nullable = false)
    private ResidentialComplex complex;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "unit_id", nullable = false)
    private Unit unit;

    @Column(name = "resident_type", nullable = false, length = 16)
    @Enumerated(EnumType.STRING)
    private ResidentType type;

    @Column(nullable = false, length = 100)
    private String nombres;

    @Column(nullable = false, length = 100)
    private String apellidos;

    @Column(nullable = false, length = 30)
    private String documento;

    @Column(nullable = false, length = 254)
    private String email;

    @Column(nullable = false, length = 30)
    private String telefono;

    @Column(nullable = false)
    private boolean active;

    protected OwnerTenant() {
    }

    public OwnerTenant(ResidentialComplex complex, Unit unit, ResidentType type, String nombres,
            String apellidos, String documento, String email, String telefono) {
        this.id = UUID.randomUUID();
        this.complex = Objects.requireNonNull(complex, "El conjunto es obligatorio");
        this.unit = Objects.requireNonNull(unit, "La unidad es obligatoria");
        this.type = Objects.requireNonNull(type, "El tipo de residente es obligatorio");
        this.nombres = requiredText(nombres, "Los nombres son obligatorios");
        this.apellidos = requiredText(apellidos, "Los apellidos son obligatorios");
        this.documento = requiredText(documento, "El documento es obligatorio");
        this.email = requiredText(email, "El correo es obligatorio");
        this.telefono = requiredText(telefono, "El teléfono es obligatorio");
        this.active = true;
    }

    private static String requiredText(String value, String message) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(message);
        }
        return trimmed;
    }

    public UUID getId() {
        return id;
    }

    public ResidentialComplex getComplex() {
        return complex;
    }

    public Unit getUnit() {
        return unit;
    }

    public ResidentType getType() {
        return type;
    }

    public String getNombres() {
        return nombres;
    }

    public String getApellidos() {
        return apellidos;
    }

    public String getDocumento() {
        return documento;
    }

    public String getEmail() {
        return email;
    }

    public String getTelefono() {
        return telefono;
    }

    public boolean isActive() {
        return active;
    }

    public void deactivate() {
        active = false;
    }

    public void reactivate() {
        active = true;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public String getFullName() {
        return Stream.of(nombres, apellidos)
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .reduce((first, second) -> first + " " + second)
                .orElse("");
    }
}
