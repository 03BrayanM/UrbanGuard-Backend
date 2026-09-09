package co.edu.unicauca.identity_service.entity;

import java.time.Instant;

import co.edu.unicauca.identity_service.enums.Rol;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * Cuenta interna de un usuario de UrbanGuard.
 *
 * <p><strong>`Usuario` NO es `Persona`.</strong>
 * <ul>
 *   <li>{@code Usuario} (este servicio) es la cuenta/login: userId de Auth0,
 *       rol dentro del conjunto y conjunto al que pertenece.</li>
 *   <li>{@code Persona} (Resident Service) es el registro censal de quién vive
 *       o trabaja en el conjunto (propietario, arrendatario, vigilante).</li>
 * </ul>
 * Son entidades distintas, en servicios distintos, con bases de datos distintas.
 *
 * <p><strong>Identificador.</strong> El identificador de negocio es {@code userId}
 * (el {@code sub} emitido por Auth0, p.ej. {@code auth0|uMxq...}). La clave
 * primaria técnica {@code id} existe aparte porque: (a) no reescribe el id que
 * dicta el proveedor de identidad, (b) permite claves compuestas/relaciones JPA
 * internas más baratas, y (c) el correo/firma de Auth0 podría cambiar de formato
 * sin tocar la identidad interna. {@code userId} es {@code UNIQUE} en base.
 */
@Entity
@Table(name = "users")
public class Usuario {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Identificador emitido por Auth0 ({@code sub}). Único. */
    @Column(name = "user_id", nullable = false, unique = true, length = 255)
    private String userId;

    @Column(nullable = false, unique = true, length = 255)
    private String email;

    /**
     * Mapeado a {@code VARCHAR} ({@code @Enumerated(EnumType.STRING)}), no al
     * tipo nativo {@code ENUM} de PostgreSQL. Ver {@link Rol} para la justificación.
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private Rol rol;

    /** Conjunto residencial al que pertenece (lógica, sin FK a otra base de datos). */
    @Column(name = "conjunto_id", nullable = false)
    private Long conjuntoId;

    /** Soft delete (HU-006): {@code false} = cuenta desactivada. */
    @Column(nullable = false)
    private boolean activo = true;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Usuario() {
        // Requerido por JPA (sin invocarlo directamente).
    }

    public static Usuario of(String userId, String email, Rol rol, Long conjuntoId) {
        Usuario u = new Usuario();
        u.userId = userId;
        u.email = email;
        u.rol = rol;
        u.conjuntoId = conjuntoId;
        u.activo = true;
        return u;
    }

    public Long getId() {
        return id;
    }

    public String getUserId() {
        return userId;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public Rol getRol() {
        return rol;
    }

    public void setRol(Rol rol) {
        this.rol = rol;
    }

    public Long getConjuntoId() {
        return conjuntoId;
    }

    public void setConjuntoId(Long conjuntoId) {
        this.conjuntoId = conjuntoId;
    }

    public boolean isActivo() {
        return activo;
    }

    public void setActivo(boolean activo) {
        this.activo = activo;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    @PrePersist
    void antesDeCrear() {
        if (email != null) {
            email = email.trim().toLowerCase();
        }
    }

    @PreUpdate
    void antesDeActualizar() {
        if (email != null) {
            email = email.trim().toLowerCase();
        }
    }
}