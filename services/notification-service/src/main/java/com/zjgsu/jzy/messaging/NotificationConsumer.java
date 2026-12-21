package com.zjgsu.jzy.messaging;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@RestController
@ConditionalOnProperty(name = "app.messaging.enabled", havingValue = "true")
public class NotificationConsumer {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationConsumer.class);
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    private final Counter consumed;
    private final Counter failed;
    private final Counter duplicates;

    public NotificationConsumer(JdbcTemplate jdbc, ObjectMapper json, MeterRegistry registry) {
        consumed = registry.counter("food.notifications", "result", "success");
        failed = registry.counter("food.notifications", "result", "failure");
        duplicates = registry.counter("food.notifications", "result", "duplicate");
        this.jdbc = jdbc;
        this.json = json;
        jdbc.execute("""
            CREATE TABLE IF NOT EXISTS order_notifications (
                event_id VARCHAR(64) PRIMARY KEY,
                order_id VARCHAR(64) NOT NULL UNIQUE,
                customer_id VARCHAR(64) NOT NULL,
                event_json VARCHAR(2048) NOT NULL
            )
            """);
    }

    @RabbitListener(queues = OrderCreated.QUEUE)
    public void receive(Message message) {
        try {
            var event = json.readValue(message.getBody(), OrderCreated.class);
            if (!OrderCreated.TYPE.equals(event.eventType()) || event.eventId() == null
                    || event.orderId() == null || event.customerId() == null || event.occurredAt() == null) {
                throw new IllegalArgumentException("Missing notification fields or invalid event type");
            }
            try {
                jdbc.update("INSERT INTO order_notifications (event_id, order_id, customer_id, event_json) VALUES (?, ?, ?, ?)",
                    event.eventId(), event.orderId(), event.customerId(), new String(message.getBody(), StandardCharsets.UTF_8));
            } catch (DuplicateKeyException duplicate) {
                duplicates.increment();
                LOG.info("DUPLICATE {} eventId={} orderId={}", event.eventType(), event.eventId(), event.orderId());
                return;
            }
            consumed.increment();
            LOG.info("CONSUMED {} eventId={} orderId={}", event.eventType(), event.eventId(), event.orderId());
        } catch (RuntimeException exception) {
            failed.increment();
            LOG.error("CONSUME_FAILED queue={} messageId={}", OrderCreated.QUEUE,
                message.getMessageProperties().getMessageId(), exception);
            throw exception;
        }
    }

    @GetMapping(value = "/api/customers/{ownerId}/order-notifications/{recordId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public String notification(@PathVariable String ownerId, @PathVariable String recordId) {
        return jdbc.query("SELECT event_json FROM order_notifications WHERE customer_id = ? AND order_id = ?",
            (row, rowNumber) -> row.getString(1), ownerId, recordId)
            .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
