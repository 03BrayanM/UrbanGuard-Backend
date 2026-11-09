package co.edu.unicauca.community_service.repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.VisitorInvitation;
import co.edu.unicauca.community_service.entity.VisitorInvitationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.query.Param;

public interface VisitorInvitationRepository extends JpaRepository<VisitorInvitation, UUID> {

    @Query(value = """
            select id, creator_user_id as "creatorUserId", visitor_name as "visitorName",
                   guest_count as "guestCount", used_at as "usedAt"
            from visitor_invitations
            where complex_id = :complexId and status = 'USED' and used_at is not null
              and (cast(:fromStart as timestamptz) is null or used_at >= :fromStart)
              and (cast(:toExclusive as timestamptz) is null or used_at < :toExclusive)
            order by used_at desc, id desc
            """,
            countQuery = """
            select count(*) from visitor_invitations
            where complex_id = :complexId and status = 'USED' and used_at is not null
              and (cast(:fromStart as timestamptz) is null or used_at >= :fromStart)
              and (cast(:toExclusive as timestamptz) is null or used_at < :toExclusive)
            """, nativeQuery = true)
    Page<HistoryProjection> findHistory(@Param("complexId") UUID complexId,
            @Param("fromStart") Instant fromStart, @Param("toExclusive") Instant toExclusive,
            Pageable pageable);

    interface HistoryProjection {
        UUID getId();
        UUID getCreatorUserId();
        String getVisitorName();
        Integer getGuestCount();
        Instant getUsedAt();
    }

    @Query("""
            select v.id as id, v.visitorName as visitorName, v.guestCount as guestCount,
                   v.visitDate as visitDate, v.status as status, v.usedAt as usedAt,
                   v.creatorUserId as creatorUserId
            from VisitorInvitation v
            where v.tokenHash = :tokenHash and v.complex.id = :complexId
            """)
    Optional<ValidationProjection> findValidationByHashAndComplex(
            @Param("tokenHash") String tokenHash, @Param("complexId") UUID complexId);

    @Modifying
    @Query(value = """
            UPDATE visitor_invitations
               SET status = 'USED', used_at = :usedAt
             WHERE token_hash = :tokenHash AND complex_id = :complexId
               AND status = 'ACTIVE' AND visit_date = :today
            """, nativeQuery = true)
    int consumeIfActiveToday(@Param("tokenHash") String tokenHash,
            @Param("complexId") UUID complexId, @Param("today") LocalDate today,
            @Param("usedAt") Instant usedAt);

    interface ValidationProjection {
        UUID getId();
        String getVisitorName();
        Integer getGuestCount();
        LocalDate getVisitDate();
        VisitorInvitationStatus getStatus();
        Instant getUsedAt();
        UUID getCreatorUserId();
    }

    @Query("""
            select v.id as id,
                   v.visitorName as visitorName,
                   v.guestCount as guestCount,
                   v.visitDate as visitDate,
                   v.status as status,
                   v.createdAt as createdAt,
                   v.usedAt as usedAt
            from VisitorInvitation v
            where v.complex.id = :complexId
              and v.creatorUserId = :creatorUserId
            order by v.visitDate desc, v.createdAt desc, v.id desc
            """)
    List<MetadataProjection> findAllMetadataByComplexAndCreator(
            @Param("complexId") UUID complexId,
            @Param("creatorUserId") UUID creatorUserId);

    @Query("""
            select v.id as id,
                   v.visitorName as visitorName,
                   v.guestCount as guestCount,
                   v.visitDate as visitDate,
                   v.status as status,
                   v.createdAt as createdAt,
                   v.usedAt as usedAt
            from VisitorInvitation v
            where v.id = :invitationId
              and v.complex.id = :complexId
              and v.creatorUserId = :creatorUserId
            """)
    Optional<MetadataProjection> findMetadataByIdAndComplexAndCreator(
            @Param("invitationId") UUID invitationId,
            @Param("complexId") UUID complexId,
            @Param("creatorUserId") UUID creatorUserId);

    @Query("""
            select v.id as id,
                   v.visitDate as visitDate,
                   v.status as status,
                   v.tokenHash as tokenHash,
                   v.encryptedToken as encryptedToken,
                   v.encryptionIv as encryptionIv,
                   v.encryptionKeyVersion as encryptionKeyVersion
            from VisitorInvitation v
            where v.id = :invitationId
              and v.complex.id = :complexId
              and v.creatorUserId = :creatorUserId
            """)
    Optional<CodeMaterialProjection> findCodeMaterialByIdAndComplexAndCreator(
            @Param("invitationId") UUID invitationId,
            @Param("complexId") UUID complexId,
            @Param("creatorUserId") UUID creatorUserId);

    interface MetadataProjection {
        UUID getId();
        String getVisitorName();
        Integer getGuestCount();
        LocalDate getVisitDate();
        VisitorInvitationStatus getStatus();
        Instant getCreatedAt();
        Instant getUsedAt();
    }

    interface CodeMaterialProjection {
        UUID getId();
        LocalDate getVisitDate();
        VisitorInvitationStatus getStatus();
        String getTokenHash();
        byte[] getEncryptedToken();
        byte[] getEncryptionIv();
        Integer getEncryptionKeyVersion();
    }
}
