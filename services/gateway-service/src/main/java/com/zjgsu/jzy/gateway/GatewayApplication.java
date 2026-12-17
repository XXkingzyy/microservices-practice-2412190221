package com.zjgsu.jzy.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpMethod;

@SpringBootApplication
public class GatewayApplication {
    // Keep the public probe working when metrics move to the private listener.
    @Bean
    @ConditionalOnProperty(name = "management.server.port", havingValue = "9080")
    RouteLocator healthProbe(RouteLocatorBuilder routes) {
        return routes.routes().route("health-probe", route -> route
            .path("/actuator/health").and().method(HttpMethod.GET)
            .uri("http://127.0.0.1:9080")).build();
    }

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
