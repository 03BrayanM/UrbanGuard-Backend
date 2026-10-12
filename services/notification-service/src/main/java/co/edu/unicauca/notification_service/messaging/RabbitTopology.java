package co.edu.unicauca.notification_service.messaging;

import co.edu.unicauca.notification_service.config.RabbitProperties;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Topología RabbitMQ declarada por configuración: exchange de eventos (topic),
 * cola principal con dead-letter hacia el DLX, y DLQ. Los publicadores solo
 * conocen el exchange; este servicio es dueño de sus colas.
 */
@Configuration
public class RabbitTopology {

	@Bean
	Declarables notificationTopology(RabbitProperties props) {
		TopicExchange events = new TopicExchange(props.exchange(), true, false);
		DirectExchange deadLetters = new DirectExchange(props.deadLetterExchange(), true, false);
		Queue queue = QueueBuilder.durable(props.queue())
				.deadLetterExchange(props.deadLetterExchange())
				.deadLetterRoutingKey(props.queue())
				.build();
		Queue dlq = QueueBuilder.durable(props.deadLetterQueue()).build();
		Declarables declarables = new Declarables(events, deadLetters, queue, dlq,
				new Binding(props.deadLetterQueue(), Binding.DestinationType.QUEUE,
						props.deadLetterExchange(), props.queue(), null));
		props.bindingKeys().forEach(key -> declarables.getDeclarables()
				.add(BindingBuilder.bind(queue).to(events).with(key)));
		return declarables;
	}
}
