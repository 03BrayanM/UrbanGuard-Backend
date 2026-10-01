package co.edu.unicauca.community_service.config;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.ZoneId;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({VisitorInvitationProperties.class, VisitorTokenProperties.class})
public class VisitorInvitationConfig {

    @Bean
    Clock visitorInvitationClock(VisitorInvitationProperties properties) {
        try {
            return Clock.system(ZoneId.of(properties.zoneId()));
        } catch (DateTimeException ex) {
            throw new IllegalStateException("Zona horaria de invitaciones inválida");
        }
    }
}
