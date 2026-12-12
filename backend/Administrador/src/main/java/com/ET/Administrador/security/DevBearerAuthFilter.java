package com.ET.Administrador.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public class DevBearerAuthFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String DEFAULT_DEV_SCOPES = "Sales.Read Sales.Write";
    private static final String DEFAULT_DEV_USER = "dev-user";

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
            if (hasNonBlankBearerToken(authHeader)) {
                String rawScopes = request.getHeader(SecurityConstants.HEADER_DEV_SCOPES);
                String effectiveScopes = (rawScopes == null || rawScopes.isBlank())
                        ? DEFAULT_DEV_SCOPES
                        : rawScopes;

                List<SimpleGrantedAuthority> authorities = Arrays.stream(effectiveScopes.split("[\\s,]+"))
                        .map(String::trim)
                        .filter(scope -> !scope.isEmpty())
                        .map(scope -> new SimpleGrantedAuthority(SecurityConstants.SCOPE_PREFIX + scope))
                        .toList();

                String rawUser = request.getHeader(SecurityConstants.HEADER_DEV_USER);
                String username = (rawUser == null || rawUser.isBlank())
                        ? DEFAULT_DEV_USER
                        : rawUser.trim();

                UsernamePasswordAuthenticationToken authentication =
                        UsernamePasswordAuthenticationToken.authenticated(username, null, authorities);
                SecurityContextHolder.getContext().setAuthentication(authentication);
            }
        }

        filterChain.doFilter(request, response);
    }

    private boolean hasNonBlankBearerToken(String authHeader) {
        if (authHeader == null || authHeader.length() <= BEARER_PREFIX.length()) {
            return false;
        }
        if (!authHeader.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            return false;
        }
        return !authHeader.substring(BEARER_PREFIX.length()).isBlank();
    }
}
