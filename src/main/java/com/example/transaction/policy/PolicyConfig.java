package com.example.transaction.policy;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PolicyConfig {
    @Bean
    public PointEarnPolicy pointEarnPolicy() {
        return ctx -> ctx.chargedAmount() / 100; // 기본 1%
    }
}
