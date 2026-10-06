package co.edu.unicauca.community_service.dto.request;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record CreateVisitorInvitationRequest(
        @NotBlank(message = "visitorName es obligatorio")
        @Size(max = 150, message = "visitorName no puede exceder 150 caracteres")
        String visitorName,

        @NotNull(message = "guestCount es obligatorio")
        @Positive(message = "guestCount debe ser mayor que cero")
        Integer guestCount,

        @NotNull(message = "visitDate es obligatorio")
        LocalDate visitDate) {
}
