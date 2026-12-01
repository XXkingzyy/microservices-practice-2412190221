package com.zjgsu.jzy.messaging;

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

    public NotificationConsumer(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
        jdbc.execute("""
            CREATE TABLE IF NOT EXISTS enrollment_notifications (
                event_id VARCHAR(64) PRIMARY KEY,
                enrollment_id VARCHAR(64) NOT NULL UNIQUE,
                student_id VARCHAR(64) NOT NULL,
                event_json VARCHAR(2048) NOT NULL
            )
            """);
    }

    @RabbitListener(queues = EnrollmentCreated.QUEUE)
    public void receive(Message message) {
        try {
            var event = json.readValue(message.getBody(), EnrollmentCreated.class);
            if (!EnrollmentCreated.TYPE.equals(event.eventType()) || event.eventId() == null
                    || event.enrollmentId() == null || event.studentId() == null || event.occurredAt() == null) {
                throw new IllegalArgumentException("Missing notification fields or invalid event type");
            }
            try {
                jdbc.update("INSERT INTO enrollment_notifications (event_id, enrollment_id, student_id, event_json) VALUES (?, ?, ?, ?)",
                    event.eventId(), event.enrollmentId(), event.studentId(), new String(message.getBody(), StandardCharsets.UTF_8));
            } catch (DuplicateKeyException duplicate) {
                LOG.info("DUPLICATE {} eventId={} enrollmentId={}", event.eventType(), event.eventId(), event.enrollmentId());
                return;
            }
            LOG.info("CONSUMED {} eventId={} enrollmentId={}", event.eventType(), event.eventId(), event.enrollmentId());
        } catch (RuntimeException exception) {
            LOG.error("CONSUME_FAILED queue={} messageId={}", EnrollmentCreated.QUEUE,
                message.getMessageProperties().getMessageId(), exception);
            throw exception;
        }
    }

    @GetMapping(value = "/api/students/{ownerId}/enrollment-notifications/{recordId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public String notification(@PathVariable String ownerId, @PathVariable String recordId) {
        return jdbc.query("SELECT event_json FROM enrollment_notifications WHERE student_id = ? AND enrollment_id = ?",
            (row, rowNumber) -> row.getString(1), ownerId, recordId)
            .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
