package co.edu.unicauca.community_service.repository;

import co.edu.unicauca.community_service.entity.Membership;

import java.util.UUID;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MembershipRepository extends JpaRepository<Membership, UUID> {
    Optional<Membership> findByUserIdAndComplex_Id(UUID userId, UUID complexId);

    @Query("""
            select m
            from Membership m
            join fetch m.complex c
            where m.userId = :userId
            """)
    java.util.List<Membership> findAllWithComplexByUserId(@Param("userId") UUID userId);
}
