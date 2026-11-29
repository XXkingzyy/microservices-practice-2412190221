package com.zjgsu.jzy.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

@Component
@RefreshScope
public class JwtLifetime {
    private static final long DEFAULT_SECONDS = 900;
    private final long seconds;

    public JwtLifetime(@Value("${app.auth.jwt-ttl-seconds:900}") String configured) {
        long value;
        try {
            value = Long.parseLong(configured);
        } catch (NumberFormatException e) {
            value = DEFAULT_SECONDS;
        }
        seconds = value >= 60 && value <= 3600 ? value : DEFAULT_SECONDS;
    }

    public long seconds() {
        return seconds;
    }
}
