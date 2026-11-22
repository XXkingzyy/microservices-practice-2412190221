package com.zjgsu.jzy.gateway;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
public class IdentityHeaders implements GlobalFilter, Ordered {
    @Override
    public int getOrder() {
        return -100;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        var clean = exchange.mutate().request(request -> request.headers(headers -> {
            headers.remove("X-User-Id");
            headers.remove("X-User-Role");
            headers.remove(HttpHeaders.AUTHORIZATION);
        })).build();
        return exchange.getPrincipal().ofType(JwtAuthenticationToken.class)
            .map(authentication -> clean.mutate().request(request -> request.headers(headers -> {
                headers.set("X-User-Id", authentication.getName());
                headers.set("X-User-Role", authentication.getToken().getClaimAsString("role"));
            })).build())
            .defaultIfEmpty(clean).flatMap(chain::filter);
    }
}
