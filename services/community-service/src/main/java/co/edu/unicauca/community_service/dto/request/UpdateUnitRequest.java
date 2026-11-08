package co.edu.unicauca.community_service.dto.request;

import co.edu.unicauca.community_service.entity.Unit;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateUnitRequest(
        @NotBlank(message = "identifier es obligatorio")
        @Size(max = Unit.MAX_IDENTIFIER_LENGTH,
                message = "identifier no puede exceder 80 caracteres")
        @Pattern(regexp = Unit.IDENTIFIER_REGEX,
                message = "identifier solo admite letras, números, espacios y guion")
        String identifier) {

    public UpdateUnitRequest {
        if (identifier != null) {
            identifier = identifier.trim();
        }
    }
}
