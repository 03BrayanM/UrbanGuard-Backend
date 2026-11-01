package co.edu.unicauca.community_service.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.Announcement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AnnouncementRepository extends JpaRepository<Announcement, UUID> {

    @Query("""
            select new co.edu.unicauca.community_service.repository.AnnouncementSummary(
                a.id, a.title, a.body, a.publishedAt,
                attachment.fileName, attachment.contentType, attachment.sizeBytes)
            from Announcement a
            left join a.attachment attachment
            where a.complex.id = :complexId
            order by a.publishedAt desc
            """)
    List<AnnouncementSummary> findSummariesByComplexId(@Param("complexId") UUID complexId);

    Optional<Announcement> findByIdAndComplex_Id(UUID id, UUID complexId);
}
