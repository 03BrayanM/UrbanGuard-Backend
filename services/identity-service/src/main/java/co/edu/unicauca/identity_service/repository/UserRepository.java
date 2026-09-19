package co.edu.unicauca.identity_service.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.identity_service.entity.Usuario;
import org.springframework.data.jpa.repository.JpaRepository;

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
}
