package co.edu.unicauca.notification_service.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.firebase")
public record FirebaseProperties(boolean enabled, String credentialsPath, String projectId) {
}
