package com.zjgsu.jzy.messaging;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class OrderMetrics {
    private final Counter committed;

    public OrderMetrics(MeterRegistry registry) {
        committed = registry.counter("food.orders.committed");
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void recordCommit(OrderCreated event) {
        committed.increment();
    }
}
