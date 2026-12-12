package com.ET.Administrador.security;

import com.ET.Administrador.config.AuthProperties;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfigurationSource;

@Configuration
@EnableWebSecurity
@ConditionalOnProperty(name = "app.auth.mode", havingValue = "entra", matchIfMissing = true)
public class EntraSecurityConfig {

    @Bean
    public SecurityFilterChain entraSecurityFilterChain(
            HttpSecurity http,
            CorsConfigurationSource corsConfigurationSource,
            SecurityErrorHandlers errorHandlers
    ) throws Exception {
        SecuritySharedConfig.applyCommonHttpSecurity(http, corsConfigurationSource, errorHandlers);
        http.oauth2ResourceServer(oauth2 -> oauth2
                .authenticationEntryPoint(errorHandlers)
                .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
        );
        return http.build();
    }

    @Bean
    @ConditionalOnMissingBean
    public JwtDecoder jwtDecoder(AuthProperties authProperties) {
        String issuerUri = authProperties.issuerUri();
        if (issuerUri.isBlank()) {
            throw new IllegalStateException(
                    "app.auth.issuer-uri (ENTRA_ISSUER_URI) must be configured when app.auth.mode=entra"
            );
        }

        NimbusJwtDecoder decoder = JwtDecoders.fromIssuerLocation(issuerUri);
        OAuth2TokenValidator<Jwt> defaultValidator = JwtValidators.createDefaultWithIssuer(issuerUri);

        if (!authProperties.audience().isBlank()) {
            OAuth2TokenValidator<Jwt> audienceValidator = new AudienceValidator(authProperties.audience());
            decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(defaultValidator, audienceValidator));
        } else {
            decoder.setJwtValidator(defaultValidator);
        }

        return decoder;
    }

    private JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(this::extractScopeAuthorities);
        return converter;
    }

    private Collection<GrantedAuthority> extractScopeAuthorities(Jwt jwt) {
        Set<GrantedAuthority> authorities = new LinkedHashSet<>();
        addScopesFromClaim(jwt.getClaim("scp"), authorities);
        addScopesFromClaim(jwt.getClaim("scope"), authorities);
        return authorities;
    }

    private void addScopesFromClaim(Object claimValue, Set<GrantedAuthority> authorities) {
        if (claimValue instanceof String scopeString) {
            Arrays.stream(scopeString.split("\\s+"))
                    .map(String::trim)
                    .filter(scope -> !scope.isEmpty())
                    .map(scope -> new SimpleGrantedAuthority(SecurityConstants.SCOPE_PREFIX + scope))
                    .forEach(authorities::add);
        } else if (claimValue instanceof Collection<?> scopeCollection) {
            scopeCollection.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .map(String::trim)
                    .filter(scope -> !scope.isEmpty())
                    .map(scope -> new SimpleGrantedAuthority(SecurityConstants.SCOPE_PREFIX + scope))
                    .forEach(authorities::add);
        }
    }
}
