package co.edu.unicauca.community_service.repository;

import java.util.UUID;

import co.edu.unicauca.community_service.entity.AnnouncementAttachment;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AnnouncementAttachmentRepository extends JpaRepository<AnnouncementAttachment, UUID> {
}
