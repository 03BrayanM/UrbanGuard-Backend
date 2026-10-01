package co.edu.unicauca.community_service.dto.response;

import java.time.LocalDate;
import java.util.UUID;

public record CreateVisitorInvitationResponse(UUID invitationId, String code, LocalDate visitDate) {
}
