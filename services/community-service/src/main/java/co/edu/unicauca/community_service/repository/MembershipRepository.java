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
    boolean existsByUserIdAndComplex_IdAndRole(UUID userId, UUID complexId, MembershipRole role);
    boolean existsByUserIdAndRole(UUID userId, MembershipRole role);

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
            """)
    List<Membership> findAllWithComplexByUserId(@Param("userId") UUID userId);

    @Query("""
            select m
            from Membership m
            join fetch m.unitReference u
            where m.complex.id = :complexId
              and m.role = :role
              and m.unitReference is not null
            """)
    List<Membership> findAllWithUnitByComplexIdAndRole(
            @Param("complexId") UUID complexId, @Param("role") MembershipRole role);

    @Query("""
            select m.userId
            from Membership m
            where m.complex.id = :complexId
              and m.role = :role
              and m.userId <> :excludeUserId
            """)
    List<UUID> findUserIdsByComplex_IdAndRoleAndUserIdNot(
            @Param("complexId") UUID complexId,
            @Param("role") MembershipRole role,
            @Param("excludeUserId") UUID excludeUserId);
}
