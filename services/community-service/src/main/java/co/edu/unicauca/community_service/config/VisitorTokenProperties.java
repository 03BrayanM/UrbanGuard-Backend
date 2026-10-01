package co.edu.unicauca.community_service.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.visitor-token")
public record VisitorTokenProperties(
        @NotBlank String encryptionKey,
        @Min(1) @Max(1) int encryptionKeyVersion) {
}
