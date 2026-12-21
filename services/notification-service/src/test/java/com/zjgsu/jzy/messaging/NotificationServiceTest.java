package com.zjgsu.jzy.messaging;

import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={
    "spring.cloud.nacos.discovery.enabled=false","spring.cloud.nacos.discovery.register-enabled=false",
    "spring.rabbitmq.listener.simple.auto-startup=false","management.health.rabbit.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:notifyunit;DB_CLOSE_DELAY=-1","spring.datasource.password=test-db"
}, webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class NotificationServiceTest {
    @Autowired NotificationConsumer worker;
    @Autowired JdbcTemplate db;
    @Autowired MeterRegistry metrics;
    @LocalServerPort int port;

    private Message event(String id,String order,String customer){
        return new Message(("{\"eventId\":\""+id+"\",\"eventType\":\"order.created.v1\",\"orderId\":\""+order+
                "\",\"customerId\":\""+customer+"\",\"occurredAt\":\"2026-12-21T00:00:00Z\"}").getBytes(StandardCharsets.UTF_8));
    }
    private int count(String order){return db.queryForObject("SELECT COUNT(*) FROM order_notifications WHERE order_id=?",Integer.class,order);}
    private HttpResponse<String> get(String owner,String order) throws Exception{
        try(var http=HttpClient.newHttpClient()){
            return http.send(HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/customers/"+owner+"/order-notifications/"+order)).GET().build(),HttpResponse.BodyHandlers.ofString());
        }
    }
    @Test void receivedEventKeepsExistingReadContractAndChecksCustomerKey() throws Exception{
        var original=event("event-1","order-1","customer-1"); worker.receive(original);
        var r=get("customer-1","order-1");
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.body()).isEqualTo(new String(original.getBody(),StandardCharsets.UTF_8));
        assertThat(get("different-customer","order-1").statusCode()).isEqualTo(404);
        assertThat(get("customer-1","missing-order").statusCode()).isEqualTo(404);
    }
    @Test void retriesAndNewEventIdForSameOrderDoNotCreateDuplicateRows(){
        double before=metrics.get("food.notifications").tag("result","duplicate").counter().count();
        var original=event("event-2","order-2","customer-2");
        worker.receive(original);worker.receive(original);worker.receive(event("event-3","order-2","customer-2"));
        assertThat(count("order-2")).isEqualTo(1);
        assertThat(metrics.get("food.notifications").tag("result","duplicate").counter().count()).isEqualTo(before+2);
    }
    @Test void invalidMessageFailsWithoutAddingARecord(){
        int before=db.queryForObject("SELECT COUNT(*) FROM order_notifications", Integer.class);
        assertThatThrownBy(()->worker.receive(new Message("{}".getBytes(StandardCharsets.UTF_8)))).isInstanceOf(IllegalArgumentException.class);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM order_notifications",Integer.class)).isEqualTo(before);
    }
}
