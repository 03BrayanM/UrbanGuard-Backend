package co.edu.unicauca.community_service.dto.response;

import java.time.Instant;

public record AnnouncementImageAccess(String url, Instant expiresAt) {
}
