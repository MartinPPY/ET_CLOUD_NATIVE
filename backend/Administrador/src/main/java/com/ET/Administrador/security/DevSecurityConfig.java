package com.ET.Administrador.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfigurationSource;

@Configuration
@EnableWebSecurity
@ConditionalOnProperty(name = "app.auth.mode", havingValue = "dev")
public class DevSecurityConfig {

    @Bean
    public SecurityFilterChain devSecurityFilterChain(
            HttpSecurity http,
            CorsConfigurationSource corsConfigurationSource,
            SecurityErrorHandlers errorHandlers
    ) throws Exception {
        SecuritySharedConfig.applyCommonHttpSecurity(http, corsConfigurationSource, errorHandlers);
        http.addFilterBefore(new DevBearerAuthFilter(), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
