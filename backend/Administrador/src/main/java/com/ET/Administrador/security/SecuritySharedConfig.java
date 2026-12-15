package com.ET.Administrador.security;

import com.ET.Administrador.config.CorsProperties;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
public class SecuritySharedConfig {

    @Bean
    public CorsConfigurationSource corsConfigurationSource(CorsProperties corsProperties) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(corsProperties.allowedOrigins());
        configuration.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
        configuration.setAllowedHeaders(List.of(
                "Authorization",
                "Content-Type",
                "Accept",
                SecurityConstants.HEADER_IDEMPOTENCY_KEY,
                SecurityConstants.HEADER_CORRELATION_ID,
                SecurityConstants.HEADER_DEV_SCOPES,
                SecurityConstants.HEADER_DEV_USER
        ));
        configuration.setExposedHeaders(List.of(SecurityConstants.HEADER_CORRELATION_ID));
        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    public static void applyCommonHttpSecurity(
            HttpSecurity http,
            CorsConfigurationSource corsConfigurationSource,
            SecurityErrorHandlers errorHandlers
    ) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(errorHandlers)
                        .accessDeniedHandler(errorHandlers)
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        // Scraped by Alloy inside the cluster. The ALB answers 403 to this path, so it is not
                        // reachable from the API Gateway (terraform/modules/alb, block_actuator_metrics).
                        .requestMatchers(HttpMethod.GET, "/actuator/prometheus").permitAll()
                        .requestMatchers(HttpMethod.GET, "/stores", "/products", "/sales", "/sales/*/status")
                        .hasAuthority(SecurityConstants.SCOPE_SALES_READ)
                        .requestMatchers(HttpMethod.POST, "/sales")
                        .hasAuthority(SecurityConstants.SCOPE_SALES_WRITE)
                        .anyRequest().authenticated()
                );
    }
}
