package com.vaultcore.wallet;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
public class VaultCoreApplication {

    public static void main(String[] args) {
        SpringApplication.run(VaultCoreApplication.class, args);
    }

    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(name = "vaultcore.reconciliation.enabled", havingValue = "true", matchIfMissing = true)
    static class SchedulingConfig {
    }
}
