package co.edu.unicauca.community_service.repository;

import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;

import java.util.List;
import java.util.UUID;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MembershipRepository extends JpaRepository<Membership, UUID> {
    Optional<Membership> findByUserIdAndComplex_Id(UUID userId, UUID complexId);
    Optional<Membership> findByUserIdAndComplex_IdAndActiveTrue(UUID userId, UUID complexId);
    Optional<Membership> findByIdAndComplex_IdAndRole(UUID id, UUID complexId, MembershipRole role);
    @Query("""
            select m
            from Membership m
            join fetch m.complex c
            where m.id = :id
              and m.complex.id = :complexId
              and m.role = :role
            """)
    Optional<Membership> findWithComplexByIdAndComplexIdAndRole(
            @Param("id") UUID id,
            @Param("complexId") UUID complexId,
            @Param("role") MembershipRole role);
    boolean existsByUserIdAndComplex_IdAndRoleAndActiveTrue(
            UUID userId, UUID complexId, MembershipRole role);
    boolean existsByUserIdAndComplex_IdAndRoleAndActiveTrueAndUnitReference_Id(
            UUID userId, UUID complexId, MembershipRole role, UUID unitId);
    boolean existsByUserIdAndComplex_IdAndRole(UUID userId, UUID complexId, MembershipRole role);
    boolean existsByUserIdAndRole(UUID userId, MembershipRole role);

    @Query("""
            select m
            from Membership m
            join fetch m.complex c
            where m.userId = :userId
              and m.active = true
            """)
    List<Membership> findAllActiveWithComplexByUserId(@Param("userId") UUID userId);

    @Query("""
            select m
            from Membership m
            join fetch m.unitReference u
            where m.complex.id = :complexId
              and m.role = :role
              and m.active = true
              and m.unitReference is not null
            """)
    List<Membership> findAllActiveWithUnitByComplexIdAndRole(
            @Param("complexId") UUID complexId, @Param("role") MembershipRole role);

    List<Membership> findAllByComplex_IdAndRoleAndActiveOrderById(
            UUID complexId, MembershipRole role, boolean active);

    List<Membership> findAllByComplex_IdAndRoleOrderById(UUID complexId, MembershipRole role);

    @Query("""
            select m
            from Membership m
            join fetch m.complex c
            join fetch m.unitReference u
            where m.id = :id
              and m.complex.id = :complexId
              and m.role = :role
            """)
    Optional<Membership> findWithComplexAndUnitByIdAndComplexIdAndRole(
            @Param("id") UUID id,
            @Param("complexId") UUID complexId,
            @Param("role") MembershipRole role);

    @Modifying
    @Query("""
            update Membership m
            set m.unit = :identifier
            where m.unitReference.id = :unitId
            """)
    int updateUnitTextByUnitReferenceId(
            @Param("unitId") UUID unitId, @Param("identifier") String identifier);

    @Query("""
            select m
            from Membership m
            join fetch m.complex c
            where m.userId = :userId
              and m.active = true
            """)
    List<Membership> findAllWithComplexByUserId(@Param("userId") UUID userId);

    @Query("""
            select m
            from Membership m
            join fetch m.unitReference u
            where m.complex.id = :complexId
              and m.role = :role
              and m.active = true
              and m.unitReference is not null
            """)
    List<Membership> findAllWithUnitByComplexIdAndRole(
            @Param("complexId") UUID complexId, @Param("role") MembershipRole role);

    /**
     * Igual que {@link #findAllWithUnitByComplexIdAndRole} pero sin filtrar por
     * {@code active}: incluye membresías inactivas para que el censo las muestre
     * como desactivadas y el ADMIN pueda reactivarlas.
     */
    @Query("""
            select m
            from Membership m
            join fetch m.unitReference u
            where m.complex.id = :complexId
              and m.role = :role
              and m.unitReference is not null
            """)
    List<Membership> findAllWithUnitAnyStateByComplexIdAndRole(
            @Param("complexId") UUID complexId, @Param("role") MembershipRole role);

    @Query("""
            select m.userId
            from Membership m
            where m.complex.id = :complexId
              and m.role = :role
              and m.active = true
              and m.userId <> :excludeUserId
            """)
    List<UUID> findUserIdsByComplex_IdAndRoleAndUserIdNot(
            @Param("complexId") UUID complexId,
            @Param("role") MembershipRole role,
            @Param("excludeUserId") UUID excludeUserId);
}
