package co.edu.unicauca.community_service.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.JoinRequest;
import co.edu.unicauca.community_service.entity.JoinRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JoinRequestRepository extends JpaRepository<JoinRequest, UUID> {
    boolean existsByUserIdAndComplex_IdAndStatus(UUID userId, UUID complexId, JoinRequestStatus status);
    Optional<JoinRequest> findByIdAndStatus(UUID id, JoinRequestStatus status);

    @Query("""
            select r from JoinRequest r
            join fetch r.complex c
            join fetch r.unit u
            where r.status = :status and exists (
              select m.id from Membership m
              where m.userId = :adminId and m.complex.id = c.id and m.role = co.edu.unicauca.community_service.entity.MembershipRole.ADMIN
            )
            order by r.createdAt
            """)
    List<JoinRequest> findForAdmin(@Param("status") JoinRequestStatus status, @Param("adminId") UUID adminId);

    @Query("""
            select r from JoinRequest r
            join fetch r.complex c
            join fetch r.unit u
            where r.userId = :userId
            order by r.createdAt desc
            """)
    List<JoinRequest> findForUser(@Param("userId") UUID userId);
}
