package com.zjgsu.jzy.gateway;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "spring.cloud.nacos.discovery.enabled=false", webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayTest {
    private static final byte[] KEY = "test-only-signing-key-32-bytes-minimum".getBytes(StandardCharsets.UTF_8);
    private static final HttpServer BACKEND = startBackend();
    private static final HttpServer NOTIFICATIONS = startBackend("notification:");
    @LocalServerPort int port;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("NOTIFICATION_SERVICE_URL", () -> "http://localhost:" + NOTIFICATIONS.getAddress().getPort());
        registry.add("app.auth.jwt-secret", () -> Base64.getEncoder().encodeToString(KEY));
        for (var service : new String[]{"USER", "MENU", "ORDER", "STUDENT", "COURSE", "ENROLLMENT"}) {
            registry.add(service + "_SERVICE_URL", () -> "http://localhost:" + BACKEND.getAddress().getPort());
        }
    }

    @AfterAll static void stopBackend() { BACKEND.stop(0); NOTIFICATIONS.stop(0); }

    @Test
    void routesAndChecksAuthorizationAndReplacesSpoofedIdentity() throws Exception {
        assertThat(send("GET", "/actuator/health", null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/dishes", null).body()).isEqualTo("/api/dishes|null|null");
        assertThat(send("GET", "/api/orders", null).statusCode()).isEqualTo(401);
        var user = jwt("USER", Instant.now().plusSeconds(300), "course-gateway");
        assertThat(send("GET", "/api/customers", user).body()).isEqualTo("/api/customers|demo-user|USER");
        assertThat(send("GET", "/api/orders", user).body()).isEqualTo("/api/orders|demo-user|USER");
        assertThat(send("GET", "/api/students", user).body()).isEqualTo("/api/students|demo-user|USER");
        assertThat(send("POST", "/api/dishes", user).statusCode()).isEqualTo(403);
        var admin = jwt("ADMIN", Instant.now().plusSeconds(300), "course-gateway");
        assertThat(send("POST", "/api/dishes", admin).body()).isEqualTo("/api/dishes|demo-user|ADMIN");
    }

    @Test
    void customerNotificationPathUsesDedicatedBackendAndStillRequiresLogin() throws Exception {
        var path="/api/customers/customer-1/order-notifications/order-1";
        assertThat(send("GET",path,null).statusCode()).isEqualTo(401);
        var token=jwt("USER",Instant.now().plusSeconds(300),"course-gateway");
        assertThat(send("GET",path,token).body()).isEqualTo("notification:"+path+"|demo-user|USER");
        assertThat(send("GET","/api/customers/customer-1",token).body()).isEqualTo("/api/customers/customer-1|demo-user|USER");
    }

    @Test
    void servesMenuAndReservesKitchenActionsForAdmins() throws Exception {
        assertThat(send("GET", "/index.html", null).body()).contains("小满食堂");
        var user = jwt("USER", Instant.now().plusSeconds(300), "course-gateway");
        var admin = jwt("ADMIN", Instant.now().plusSeconds(300), "course-gateway");
        for (String action : List.of("confirm", "complete")) {
            var path = "/api/orders/42/" + action;
            assertThat(send("POST", path, user).statusCode()).isEqualTo(403);
            assertThat(send("POST", path, admin).statusCode()).isEqualTo(200);
        }
    }

    @Test
    void rejectsInvalidExpiredAndWrongAudienceTokens() throws Exception {
        assertThat(send("GET", "/api/orders", "invalid").statusCode()).isEqualTo(401);
        assertThat(send("GET", "/api/orders", jwt("USER", Instant.now().minusSeconds(300), "course-gateway")).statusCode()).isEqualTo(401);
        assertThat(send("GET", "/api/orders", jwt("USER", Instant.now().plusSeconds(300), "other-audience")).statusCode()).isEqualTo(401);
    }

    private static String jwt(String role, Instant expiry, String audience) throws JOSEException {
        var token = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), new JWTClaimsSet.Builder()
            .issuer("course-user-service").audience(audience).subject("demo-user")
            .expirationTime(Date.from(expiry)).claim("role", role).build());
        token.sign(new MACSigner(KEY));
        return token.serialize();
    }

    private HttpResponse<String> send(String method, String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("X-User-Id", "forged-id").header("X-User-Role", "ADMIN")
            .method(method, HttpRequest.BodyPublishers.noBody());
        if (token != null) { request.header("Authorization", "Bearer " + token); }
        try (var client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static HttpServer startBackend(){return startBackend("");}
    private static HttpServer startBackend(String prefix) {
        try {
            var server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", exchange -> {
                try (exchange) {
                    var headers = exchange.getRequestHeaders();
                    var body = (prefix + exchange.getRequestURI().getPath() + "|" + headers.getFirst("X-User-Id")
                        + "|" + headers.getFirst("X-User-Role")).getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                }
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
