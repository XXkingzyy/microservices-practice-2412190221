package com.zjgsu.jzy.messaging;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static com.zjgsu.jzy.messaging.EnrollmentCreated.EXCHANGE;
import static com.zjgsu.jzy.messaging.EnrollmentCreated.QUEUE;
import static com.zjgsu.jzy.messaging.EnrollmentCreated.TYPE;

@Configuration
@ConditionalOnProperty(name = "app.messaging.enabled", havingValue = "true")
public class MessagingTopology {
    @Bean
    Declarables eventBindings() {
        var events = new TopicExchange(EXCHANGE);
        var deadLetters = new DirectExchange(EXCHANGE + ".dead");
        var notifications = QueueBuilder.durable(QUEUE)
            .deadLetterExchange(deadLetters.getName()).deadLetterRoutingKey(TYPE).build();
        var failed = QueueBuilder.durable(QUEUE + ".dlq").build();
        return new Declarables(events, deadLetters, notifications, failed,
            BindingBuilder.bind(notifications).to(events).with(TYPE),
            BindingBuilder.bind(failed).to(deadLetters).with(TYPE));
    }
}
