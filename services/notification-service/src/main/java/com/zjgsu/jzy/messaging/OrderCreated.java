package com.zjgsu.jzy.messaging;

import java.time.Instant;

public record OrderCreated(String eventId, String eventType, String orderId, String customerId, Instant occurredAt) {
    public static final String TYPE = "order.created.v1";
    public static final String EXCHANGE = "food.events";
    public static final String QUEUE = "food.order.notification";
}
