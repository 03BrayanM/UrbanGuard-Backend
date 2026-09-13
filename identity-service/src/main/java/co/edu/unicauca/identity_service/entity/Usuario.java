package co.edu.unicauca.identity_service.entity;

import java.time.Instant;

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
 *   <li>{@code Usuario} (este servicio) es la cuenta/login: userId de Auth0 y
 *       los datos personales de la cuenta. Sin rol ni conjunto: esos conceptos
 *       viven en el token (claims emitidos por Auth0) y en los servicios de
 *       dominio, no en la User Database.</li>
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

    @Column(length = 100)
    private String nombres;

    @Column(length = 100)
    private String apellidos;

    @Column(length = 30)
    private String telefono;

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

    public static Usuario of(String userId, String email, String nombres, String apellidos, String telefono) {
        Usuario u = new Usuario();
        u.userId = userId;
        u.email = email;
        u.nombres = nombres;
        u.apellidos = apellidos;
        u.telefono = telefono;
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