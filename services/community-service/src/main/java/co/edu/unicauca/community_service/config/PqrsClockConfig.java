package co.edu.unicauca.community_service.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PqrsClockConfig {
    @Bean("pqrsClock")
    Clock pqrsClock() {
        return Clock.systemUTC();
    }
}
