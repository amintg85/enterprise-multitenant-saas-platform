package com.nimbus.saas.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(
        info = @Info(title = "Nimbus API", version = "1.0.0",
                description = "Multi-tenant subscription & revenue operations platform. Authenticate with POST /api/auth/login, "
                        + "then use the access token as a Bearer token. Every tenant endpoint is scoped to the organization in the token."),
        security = @SecurityRequirement(name = "bearer"))
@SecurityScheme(name = "bearer", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
public class CoreConfig {
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
