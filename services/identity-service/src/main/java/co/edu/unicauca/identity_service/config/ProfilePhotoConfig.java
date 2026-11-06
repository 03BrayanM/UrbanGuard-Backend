package co.edu.unicauca.identity_service.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ProfilePhotoConfig {
    @Bean
    Clock profilePhotoClock() {
        return Clock.systemUTC();
    }
}
