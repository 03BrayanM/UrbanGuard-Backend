package co.edu.unicauca.notification_service.messaging;

import co.edu.unicauca.notification_service.config.RabbitProperties;
import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.config.RetryInterceptorBuilder;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.boot.amqp.autoconfigure.SimpleRabbitListenerContainerFactoryConfigurer;
import org.springframework.amqp.rabbit.retry.RejectAndDontRequeueRecoverer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Contenedor del listener con reintento de backoff exponencial limitado: un
 * fallo transitorio reintenta con espera creciente; agotados los intentos, el
 * recuperador rechaza sin reencolar y el mensaje cae a la DLQ por el
 * dead-letter del broker. Los rechazos directos (mensaje inválido) no se
 * reintentan: van al recuperador (DLQ) en el primer intento.
 */
@Configuration
public class RabbitListenerConfig {

	@Bean("retryContainerFactory")
	SimpleRabbitListenerContainerFactory retryContainerFactory(ConnectionFactory connectionFactory,
			SimpleRabbitListenerContainerFactoryConfigurer configurer, RabbitProperties props) {
		SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
		// Hereda spring.rabbitmq.listener.simple.* (auto-startup, ack, prefetch...).
		configurer.configure(factory, connectionFactory);
		factory.setAdviceChain(retryInterceptor(props));
		return factory;
	}

	private MethodInterceptor retryInterceptor(RabbitProperties props) {
		// maxRetries = reintentos tras el primer intento (5 intentos = 4 reintentos).
		return RetryInterceptorBuilder.stateless()
				.maxRetries(Math.max(0, props.retryMaxAttempts() - 1))
				.backOffOptions(props.retryInitialInterval().toMillis(),
						props.retryMultiplier(), props.retryMaxInterval().toMillis())
				.configureRetryPolicy(builder -> builder.excludes(AmqpRejectAndDontRequeueException.class))
				.recoverer(new RejectAndDontRequeueRecoverer())
				.build();
	}
}
