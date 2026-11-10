package com.zjgsu.jzy;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.cloud.openfeign.clientconfig.HttpClient5FeignConfiguration.HttpClientBuilderCustomizer;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
@EnableFeignClients
public class Application {
    @Bean
    HttpClientBuilderCustomizer disableTransportRetries() {
        return builder -> builder.disableAutomaticRetries();
    }

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
