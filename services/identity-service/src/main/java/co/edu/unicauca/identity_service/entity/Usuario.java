package co.edu.unicauca.identity_service.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * Cuenta interna de un usuario de UrbanGuard — usuario puro.
 *
 * <p><strong>`Usuario` NO es `Persona`.</strong>
 * <ul>
 *   <li>{@code Usuario} (este servicio) es la cuenta interna: UUID público,
 *       correlación técnica con Auth0 y datos personales opcionales. No guarda
 *       membresías ni roles residenciales; community-service es su fuente de verdad.</li>
 *   <li>{@code Persona} (Resident Service) es el registro censal de quién vive
 *       o trabaja en el conjunto (propietario, arrendatario, vigilante).</li>
 * </ul>
 * Son entidades distintas, en servicios distintos, con bases de datos distintas.
 *
 * <p><strong>Identificadores.</strong> {@code id} es la PK técnica local;
 * {@code publicId} es la identidad estable entre servicios; {@code auth0Subject}
 * corresponde al {@code sub} del JWT y es únicamente la correlación con Auth0.
 * Los tres valores son distintos. La columna física heredada del subject sigue
 * llamándose {@code user_id}; su renombrado queda para una migración futura.
 */
@Entity
@Table(name = "users")
public class Usuario {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Identificador de dominio entre servicios. Nunca es la PK JPA ni el subject. */
    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    private UUID publicId;

    /** Correlación técnica con Auth0. La columna física user_id es deuda legacy. */
    @Column(name = "user_id", nullable = false, unique = true, length = 255)
    private String auth0Subject;

    @Column(unique = true, length = 255)
    private String email;

    @Column(length = 100)
    private String nombres;

    @Column(length = 100)
    private String apellidos;

    @Column(length = 30)
    private String telefono;

    @Column(name = "profile_photo_asset_id", length = 255, updatable = false)
    private String profilePhotoAssetId;

    @Column(name = "profile_photo_public_id", length = 512, updatable = false)
    private String profilePhotoPublicId;

    @Column(name = "profile_photo_format", length = 16, updatable = false)
    private String profilePhotoFormat;

    @Column(name = "profile_photo_revision", nullable = false, updatable = false)
    private long profilePhotoRevision;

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

    public static Usuario of(String auth0Subject, String email, String nombres, String apellidos, String telefono) {
        Usuario u = new Usuario();
        u.publicId = UUID.randomUUID();
        u.auth0Subject = auth0Subject;
        u.email = email;
        u.nombres = nombres;
        u.apellidos = apellidos;
        u.telefono = telefono;
        u.activo = true;
        return u;
    }

    public static Usuario ofAuthenticatedSubject(String auth0Subject) {
        return of(auth0Subject, null, null, null, null);
    }

    public Long getId() {
        return id;
    }

    public UUID getPublicId() {
        return publicId;
    }

    public String getAuth0Subject() {
        return auth0Subject;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getNombres() {
        return nombres;
    }

    public void setNombres(String nombres) {
        this.nombres = nombres;
    }

    public String getApellidos() {
        return apellidos;
    }

    public void setApellidos(String apellidos) {
        this.apellidos = apellidos;
    }

    public String getTelefono() {
        return telefono;
    }

    public String getProfilePhotoAssetId() { return profilePhotoAssetId; }

    public String getProfilePhotoPublicId() { return profilePhotoPublicId; }

    public String getProfilePhotoFormat() { return profilePhotoFormat; }

    public long getProfilePhotoRevision() { return profilePhotoRevision; }

    public void setTelefono(String telefono) {
        this.telefono = telefono;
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

    private void normalizarTextos() {
        if (email != null) {
            email = email.trim().toLowerCase();
        }
        if (nombres != null) {
            nombres = nombres.trim();
        }
        if (apellidos != null) {
            apellidos = apellidos.trim();
        }
        if (telefono != null) {
            telefono = telefono.trim();
        }
    }

    @PrePersist
    void antesDeCrear() {
        normalizarTextos();
    }

    @PreUpdate
    void antesDeActualizar() {
        normalizarTextos();
    }
}
