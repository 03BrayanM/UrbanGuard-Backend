package co.edu.unicauca.community_service.messaging;

import co.edu.unicauca.community_service.config.RabbitProperties;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Declara el exchange de eventos de dominio. Es idempotente: el mismo
 * exchange lo declara notification-service para sus colas. Este servicio solo
 * publica; no declara ni consume colas.
 */
@Configuration
@EnableConfigurationProperties(RabbitProperties.class)
public class RabbitEventsConfig {

    @Bean
    TopicExchange domainEventsExchange(RabbitProperties props) {
        return new TopicExchange(props.exchange(), true, false);
    }
}
