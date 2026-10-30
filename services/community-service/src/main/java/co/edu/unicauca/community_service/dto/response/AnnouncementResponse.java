package co.edu.unicauca.community_service.dto.response;

import java.time.Instant;
import java.util.UUID;

public record AnnouncementResponse(UUID announcementId, String title, String body, Instant publishedAt,
        AnnouncementAttachmentResponse attachment) {
}
