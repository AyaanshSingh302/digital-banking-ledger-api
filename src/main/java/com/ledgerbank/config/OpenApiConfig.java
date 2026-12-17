package com.ledgerbank.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI ledgerOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Secure Digital Banking & Ledger API")
                        .version("1.0.0")
                        .description("Transactional double-entry digital banking API with RS256 JWT/OAuth2 security, RBAC, idempotent payment processing, and deadlock-free pessimistic database locking."))
                .components(new Components()
                        .addSecuritySchemes("bearerAuth", new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("RS256 OAuth2 Bearer JWT issued by POST /api/v1/auth/token")));
    }
}
