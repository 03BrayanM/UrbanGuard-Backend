package co.edu.unicauca.community_service.dto.request;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CreateJoinRequest(@NotNull UUID complexId, @NotNull UUID unitId,
        @NotBlank String codigo) {
}
