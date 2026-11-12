package co.edu.unicauca.community_service.dto.request;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

public record CreateJoinRequest(@NotNull UUID complexId, @NotNull UUID unitId, String codigo) {

    public CreateJoinRequest(UUID complexId, UUID unitId) {
        this(complexId, unitId, null);
    }
}
