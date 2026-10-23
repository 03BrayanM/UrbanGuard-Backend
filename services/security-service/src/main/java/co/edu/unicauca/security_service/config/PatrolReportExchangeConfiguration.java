package co.edu.unicauca.security_service.config;

import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PatrolReportExchangeConfiguration {
    @Bean
    TopicExchange patrolDomainEventsExchange(@Value("${app.rabbit.exchange:urbanguard.events}") String name) {
        return new TopicExchange(name, true, false);
    }
}
