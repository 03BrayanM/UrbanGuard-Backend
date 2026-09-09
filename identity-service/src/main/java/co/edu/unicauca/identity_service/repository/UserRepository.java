package co.edu.unicauca.identity_service.repository;

import java.util.List;
import java.util.Optional;

import co.edu.unicauca.identity_service.entity.Usuario;
import co.edu.unicauca.identity_service.enums.Rol;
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
 * aquí: {@code UNIQUE(user_id)} y {@code UNIQUE(email)} son el candado final de
 * idempotencia (sección 20).
 */
public interface UserRepository extends JpaRepository<Usuario, Long> {

    Optional<Usuario> findByUserId(String userId);

    Optional<Usuario> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    /** Consulta administrativa típica: usuarios activos de un conjunto. */
    List<Usuario> findAllByConjuntoIdAndActivoTrue(Long conjuntoId);

    List<Usuario> findAllByConjuntoIdAndRolAndActivoTrue(Long conjuntoId, Rol rol);

    Optional<Usuario> findByConjuntoIdAndUserIdAndActivoTrue(Long conjuntoId, String userId);
}