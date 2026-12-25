package com.tomatolive.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI tomatoOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Tomato Live API")
                        .version("1.0.0")
                        .description("""
                                Distributed Order Dispatch & Live Tracking Backend.
                                
                                **Real-time tracking**:
                                - SSE endpoint: `GET /api/orders/{id}/track`
                                - WebSocket (STOMP): connect to `/ws`, subscribe to `/topic/orders/{id}`
                                
                                **Payment Webhook**:
                                - `POST /api/payments/webhook` with header `X-Signature: t=<unix>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>`
                                """)
                        .contact(new Contact().name("Tomato Live Engineering")))
                .addSecurityItem(new SecurityRequirement().addList("bearerAuth"))
                .components(new Components()
                        .addSecuritySchemes("bearerAuth", new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("JWT token obtained from /api/auth/login, /api/auth/register, or /api/eval/actors")));
    }
}
