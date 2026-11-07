package co.edu.unicauca.identity_service.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.identity_service.entity.Usuario;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

/**
 * Acceso a datos de {@code Usuario}. Spring Data JPA provee:
 * <ul>
 *   <li>Implementación automática del repositorio (sin DAO manual SQL).</li>
 *   <li>Métodos CRUD y de consulta (find/save/delete/count/exists).</li>
 *   <li>Derivación de queries a partir del nombre del método (findByEmail…).</li>
 *   <li>Transaccionalidad y gestión del {@code EntityManager} por debajo.</li>
 * </ul>
 * Las restricciones reales de unicidad viven en el esquema (Flyway), no solo
 * aquí: {@code UNIQUE(user_id)} protege el JIT concurrente y
 * {@code UNIQUE(public_id)} protege la identidad interna.
 */
public interface UserRepository extends JpaRepository<Usuario, Long> {

    Optional<Usuario> findByAuth0Subject(String auth0Subject);

    Optional<Usuario> findByPublicId(UUID publicId);

    Optional<Usuario> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    /** Consulta administrativa típica: usuarios activos. */
    List<Usuario> findAllByActivoTrue();

    /** Listado administrativo de cuentas desactivadas (soft delete, historial conservado). */
    List<Usuario> findAllByActivoFalse();

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            update Usuario u set u.profilePhotoAssetId = :assetId,
                u.profilePhotoPublicId = :publicId, u.profilePhotoFormat = :format,
                u.profilePhotoRevision = u.profilePhotoRevision + 1, u.updatedAt = :updatedAt
            where u.publicId = :userId and u.profilePhotoRevision = :expectedRevision and u.activo = true
            """)
    int replaceProfilePhoto(@Param("userId") UUID userId, @Param("expectedRevision") long expectedRevision,
            @Param("assetId") String assetId, @Param("publicId") String publicId,
            @Param("format") String format, @Param("updatedAt") Instant updatedAt);
}
