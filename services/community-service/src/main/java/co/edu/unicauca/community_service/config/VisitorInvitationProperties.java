package co.edu.unicauca.community_service.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.visitor-invitation")
public record VisitorInvitationProperties(@NotBlank String zoneId) {
}
