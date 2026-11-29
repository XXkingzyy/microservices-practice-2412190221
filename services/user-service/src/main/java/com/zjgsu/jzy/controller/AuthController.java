package com.zjgsu.jzy.controller;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.zjgsu.jzy.config.JwtLifetime;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;

@RestController
@ConditionalOnProperty(name = "app.auth.enabled", havingValue = "true")
public class AuthController {
    private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder(12);
    private final String unknownHash = bcrypt.encode(java.util.UUID.randomUUID().toString());
    private final JdbcTemplate jdbc;
    private final MACSigner signer;
    private final JwtLifetime jwtLifetime;
    private final String userPassword;
    private final String adminPassword;

    public AuthController(JdbcTemplate jdbc, JwtLifetime jwtLifetime,
                          @Value("${app.auth.jwt-secret}") String secret,
                          @Value("${app.auth.user-password}") String userPassword,
                          @Value("${app.auth.admin-password}") String adminPassword) throws JOSEException {
        this.jdbc = jdbc;
        this.jwtLifetime = jwtLifetime;
        this.signer = new MACSigner(Base64.getDecoder().decode(secret));
        this.userPassword = userPassword;
        this.adminPassword = adminPassword;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initializeAccounts() {
        jdbc.execute("""
            CREATE TABLE IF NOT EXISTS auth_accounts (
                username VARCHAR(64) PRIMARY KEY,
                password_hash VARCHAR(100) NOT NULL,
                role VARCHAR(16) NOT NULL
            )
            """);
        seed("demo-user", userPassword, "USER");
        seed("demo-admin", adminPassword, "ADMIN");
    }

    private void seed(String username, String password, String role) {
        var account = find(username);
        if (password.isBlank() || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalStateException("Set a nonblank local password of at most 72 bytes for " + username);
        }
        if (account == null) {
            jdbc.update("INSERT INTO auth_accounts (username, password_hash, role) VALUES (?, ?, ?)",
                username, bcrypt.encode(password), role);
        } else if (!bcrypt.matches(password, account.passwordHash())) {
            jdbc.update("UPDATE auth_accounts SET password_hash = ? WHERE username = ?",
                bcrypt.encode(password), username);
        }
    }

    private Account find(String username) {
        return jdbc.query("SELECT password_hash, role FROM auth_accounts WHERE username = ?",
            (row, index) -> new Account(row.getString("password_hash"), row.getString("role")), username)
            .stream().findFirst().orElse(null);
    }

    @PostMapping("/api/auth/login")
    public ResponseEntity<LoginResult> login(@RequestBody Credentials credentials) throws JOSEException {
        var username = credentials.username();
        var password = credentials.password();
        if (username == null || username.length() > 64 || password == null || password.length() > 72
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }
        var account = find(username);
        if (!bcrypt.matches(password, account == null ? unknownHash : account.passwordHash()) || account == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }

        var now = Instant.now();
        long ttlSeconds = jwtLifetime.seconds();
        var token = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), new JWTClaimsSet.Builder()
            .issuer("course-user-service").audience("course-gateway").subject(username)
            .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(ttlSeconds)))
            .claim("role", account.role()).build());
        token.sign(signer);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(new LoginResult(token.serialize(), "Bearer", ttlSeconds, account.role()));
    }

    public record Credentials(String username, String password) {}
    public record LoginResult(String accessToken, String tokenType, long expiresIn, String role) {}
    private record Account(String passwordHash, String role) {}
}
