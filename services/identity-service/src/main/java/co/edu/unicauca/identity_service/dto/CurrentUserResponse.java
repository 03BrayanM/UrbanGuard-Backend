package co.edu.unicauca.identity_service.dto;

import java.util.UUID;

/** Contrato mínimo para la identidad interna del portador del JWT. */
public record CurrentUserResponse(UUID id) {
}
