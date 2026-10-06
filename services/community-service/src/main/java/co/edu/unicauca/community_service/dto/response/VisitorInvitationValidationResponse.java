package co.edu.unicauca.community_service.dto.response;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.VisitorInvitationStatus;

public record VisitorInvitationValidationResponse(UUID invitationId, String visitorName,
        Integer guestCount, LocalDate visitDate, VisitorInvitationStatus status, Instant usedAt) {
}
