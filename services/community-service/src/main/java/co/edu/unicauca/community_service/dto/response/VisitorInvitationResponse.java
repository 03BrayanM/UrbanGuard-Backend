package co.edu.unicauca.community_service.dto.response;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record VisitorInvitationResponse(
        UUID invitationId,
        String visitorName,
        Integer guestCount,
        LocalDate visitDate,
        VisitorInvitationFunctionalStatus status,
        Instant createdAt,
        Instant usedAt) {
}
