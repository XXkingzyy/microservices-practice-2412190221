package com.zjgsu.jzy.messaging;

import java.time.Instant;

public record EnrollmentCreated(String eventId, String eventType, String enrollmentId, String studentId, String courseId, Instant occurredAt) {
    public static final String TYPE = "enrollment.created.v1";
    public static final String EXCHANGE = "classroom.events";
    public static final String QUEUE = "classroom.enrollment.notification";
}
