package com.pctheone.money_flow.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;


@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${app.cors.allowed-origins:http://localhost:5173}")
    private String[] allowedOrigins;

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        //---- PUT edits a transaction, DELETE removes it; without them the browser's CORS preflight
        //---- on the edit dialog is rejected with 403 "Invalid CORS request".
        registry.addMapping("/api/transactions/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET", "PUT", "DELETE");
        //---- PUT renames an account, DELETE removes it (cascade). GET lists them.
        registry.addMapping("/api/accounts/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET", "PUT", "DELETE");
        //---- Credentials so the HttpOnly refresh cookie travels on cross-origin dev setups (localhost:5173 -> :8080).
        registry.addMapping("/api/auth/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("POST")
                .allowCredentials(true);
        //---- GET /me and /export, POST invite and terms acceptance, DELETE for account deletion.
        registry.addMapping("/api/owner/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET", "POST", "DELETE");
        //---- GET lists the owner's categories, POST creates one (PWA: "create Saúde and register").
        registry.addMapping("/api/categories/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET", "POST");
        //---- PWA onboarding: status, language (POST first time, PUT from settings), accounts done, finish.
        registry.addMapping("/api/onboarding/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET", "POST", "PUT");
        //---- PWA capture: a typed sentence (JSON) or a voice note (multipart) becomes a transaction.
        registry.addMapping("/api/capture/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("POST");
        //---- Investment portfolio (PCT-117): summary, positions and movements.
        registry.addMapping("/api/portfolio/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET", "POST", "DELETE");
        //---- Admin volumetry dashboard (read-only, gated by app.admin-owner-ids in the controller).
        registry.addMapping("/api/admin/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET");
    }
}
