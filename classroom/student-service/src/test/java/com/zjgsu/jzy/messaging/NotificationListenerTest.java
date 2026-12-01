package com.zjgsu.jzy.messaging;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationListenerTest {
    @Test
    void duplicateDeliveryPersistsOneNotification() {
        var database = new EmbeddedDatabaseBuilder().generateUniqueName(true)
            .setType(EmbeddedDatabaseType.H2).build();
        try {
            var jdbc = new JdbcTemplate(database);
            var json = JsonMapper.builder().build();
            var consumer = new NotificationConsumer(jdbc, json);
            var event = new EnrollmentCreated("event-1", EnrollmentCreated.TYPE,
                "enrollment-1", "student-1", "course-1", Instant.parse("2026-11-30T08:00:00Z"));
            var message = MessageBuilder.withBody(json.writeValueAsBytes(event)).setMessageId(event.eventId()).build();
            consumer.receive(message);
            consumer.receive(message);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM enrollment_notifications", Integer.class))
                .isEqualTo(1);
            assertThat(json.readValue(consumer.notification("student-1", "enrollment-1"), EnrollmentCreated.class))
                .isEqualTo(event);
        } finally {
            database.shutdown();
        }
    }
}
