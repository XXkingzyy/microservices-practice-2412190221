package com.zjgsu.jzy.gateway;

import javax.crypto.spec.SecretKeySpec;
import java.util.Base64;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;

@Configuration
public class GatewaySecurity {
    @Bean
    ReactiveJwtDecoder jwtDecoder(@Value("${app.auth.jwt-secret}") String secret) {
        var bytes = Base64.getDecoder().decode(secret);
        if (bytes.length < 32) {
            throw new IllegalArgumentException("APP_AUTH_JWT_SECRET must encode at least 32 random bytes");
        }
        var decoder = NimbusReactiveJwtDecoder.withSecretKey(new SecretKeySpec(bytes, "HmacSHA256"))
            .macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
            JwtValidators.createDefaultWithIssuer("course-user-service"),
            token -> token.getAudience() != null && token.getAudience().contains("course-gateway")
                && token.getExpiresAt() != null && token.getSubject() != null && !token.getSubject().isBlank()
                && ("USER".equals(token.getClaimAsString("role")) || "ADMIN".equals(token.getClaimAsString("role")))
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"))));
        return decoder;
    }

    @Bean
    SecurityWebFilterChain authorization(ServerHttpSecurity http) {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt ->
            List.of(new SimpleGrantedAuthority("ROLE_" + jwt.getClaimAsString("role"))));
        return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
            .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
            .authorizeExchange(rules -> rules
                .matchers(exchange -> {
                    var request = exchange.getRequest();
                    var address = request.getLocalAddress();
                    return address != null && address.getPort() == 9080
                        && HttpMethod.GET.equals(request.getMethod())
                        && "/actuator/prometheus".equals(request.getPath().value())
                        ? MatchResult.match() : MatchResult.notMatch();
                }).permitAll()
                .pathMatchers(HttpMethod.GET, "/actuator/health", "/api/dishes", "/api/dishes/**").permitAll()
                .pathMatchers(HttpMethod.GET, "/", "/index.html", "/canteen.css", "/canteen.js", "/food/*.svg").permitAll()
                .pathMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                .pathMatchers(HttpMethod.POST, "/api/orders/*/confirm", "/api/orders/*/complete").hasRole("ADMIN")
                .pathMatchers("/api/dishes", "/api/dishes/**").hasRole("ADMIN")
                .pathMatchers("/api/customers", "/api/customers/**", "/api/orders", "/api/orders/**",
                    "/api/students", "/api/students/**", "/api/courses", "/api/courses/{id}",
                    "/api/enrollments", "/api/enrollments/**").hasAnyRole("USER", "ADMIN")
                .anyExchange().denyAll())
            .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(
                new ReactiveJwtAuthenticationConverterAdapter(converter))))
            .build();
    }
}
