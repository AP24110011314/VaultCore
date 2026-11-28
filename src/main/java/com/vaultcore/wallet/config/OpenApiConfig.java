package com.vaultcore.wallet.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI vaultCoreOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("VaultCore API")
                        .description("High-performance double-entry virtual credit ledger service")
                        .version("1.0.0"))
                .components(new Components()
                        .addSecuritySchemes("apiKey", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER)
                                .name("X-API-Key")
                                .description("Client API key when vaultcore.security.enabled=true"))
                        .addSecuritySchemes("adminBasic", new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("basic")
                                .description("Admin HTTP Basic credentials when vaultcore.security.enabled=true")));
    }
}
