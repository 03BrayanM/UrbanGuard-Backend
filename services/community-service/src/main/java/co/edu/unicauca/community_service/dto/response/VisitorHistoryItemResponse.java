package co.edu.unicauca.community_service.dto.response;

import java.time.Instant;
import java.util.UUID;

public record VisitorHistoryItemResponse(UUID invitationId, String creatorName,
        String visitorName, Integer guestCount, Instant actualEntryAt) {
}
