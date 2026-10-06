package co.edu.unicauca.community_service.dto.request;

import jakarta.validation.constraints.NotBlank;

public record ValidateVisitorInvitationRequest(@NotBlank String code) {
}
