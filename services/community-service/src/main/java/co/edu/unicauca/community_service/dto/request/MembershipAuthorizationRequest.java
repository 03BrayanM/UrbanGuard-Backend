package co.edu.unicauca.community_service.dto.request;

import jakarta.validation.constraints.NotNull;

public record MembershipAuthorizationRequest(@NotNull String requiredRole) {
}
