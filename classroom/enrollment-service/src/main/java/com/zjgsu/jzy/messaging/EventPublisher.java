package com.zjgsu.jzy.messaging;

import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.ObjectMapper;

@Component
@ConditionalOnProperty(name = "app.messaging.enabled", havingValue = "true")
public class EventPublisher {
    private static final Logger LOG = LoggerFactory.getLogger(EventPublisher.class);
    private final RabbitTemplate rabbit;
    private final ObjectMapper json;

    public EventPublisher(RabbitTemplate rabbit, ObjectMapper json) {
        this.rabbit = rabbit;
        this.json = json;
    }

    @TransactionalEventListener
    public void publish(EnrollmentCreated event) {
        try {
            var message = MessageBuilder.withBody(json.writeValueAsBytes(event))
                .setContentType("application/json").setMessageId(event.eventId())
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT).build();
            var correlation = new CorrelationData(event.eventId());
            rabbit.send(EnrollmentCreated.EXCHANGE, EnrollmentCreated.TYPE, message, correlation);
            var confirmation = correlation.getFuture().get(3, TimeUnit.SECONDS);
            if (!confirmation.ack() || correlation.getReturned() != null) {
                throw new IllegalStateException("Broker rejected the event or no queue matched");
            }
            LOG.info("PUBLISHED {} eventId={} enrollmentId={}", event.eventType(), event.eventId(), event.enrollmentId());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            LOG.error("PUBLISH_FAILED {} eventId={}", event.eventType(), event.eventId(), exception);
        } catch (Exception exception) {
            LOG.error("PUBLISH_FAILED {} eventId={}", event.eventType(), event.eventId(), exception);
        }
    }
}
