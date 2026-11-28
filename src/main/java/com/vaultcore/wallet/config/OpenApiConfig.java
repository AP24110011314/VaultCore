package com.vaultcore.wallet.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI vaultCoreOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("VaultCore Wallet Service API")
                        .version("1.0.0")
                        .description("Double-entry virtual wallet service API with HTTP Basic authentication, per-user authorization, idempotency ownership, and reconciliation"))
                .addSecurityItem(new SecurityRequirement().addList("BasicAuth"))
                .components(new Components()
                        .addSecuritySchemes("BasicAuth", new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("basic")
                                .description("User or Admin email + password HTTP Basic credentials")));
    }
}
