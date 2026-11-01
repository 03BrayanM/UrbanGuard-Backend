package co.edu.unicauca.community_service.repository;

import java.time.Instant;
import java.util.UUID;

public record AnnouncementSummary(UUID id, String title, String body, Instant publishedAt,
        String fileName, String contentType, Long sizeBytes) {
}
