package com.ET.Administrador.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdResponseFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String incoming = request.getHeader(SecurityConstants.HEADER_CORRELATION_ID);
        String correlationId = (incoming == null || incoming.isBlank())
                ? UUID.randomUUID().toString()
                : incoming.trim();

        response.setHeader(SecurityConstants.HEADER_CORRELATION_ID, correlationId);

        HttpServletRequest downstreamRequest = correlationId.equals(incoming)
                ? request
                : new CorrelationIdRequestWrapper(request, correlationId);

        filterChain.doFilter(downstreamRequest, response);
    }

    private static final class CorrelationIdRequestWrapper extends HttpServletRequestWrapper {

        private final String correlationId;

        private CorrelationIdRequestWrapper(HttpServletRequest request, String correlationId) {
            super(request);
            this.correlationId = correlationId;
        }

        @Override
        public String getHeader(String name) {
            if (SecurityConstants.HEADER_CORRELATION_ID.equalsIgnoreCase(name)) {
                return correlationId;
            }
            return super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            if (SecurityConstants.HEADER_CORRELATION_ID.equalsIgnoreCase(name)) {
                return Collections.enumeration(List.of(correlationId));
            }
            return super.getHeaders(name);
        }

        @Override
        public Enumeration<String> getHeaderNames() {
            List<String> names = new ArrayList<>();
            boolean hasCorrelationHeader = false;
            Enumeration<String> existing = super.getHeaderNames();
            if (existing != null) {
                while (existing.hasMoreElements()) {
                    String headerName = existing.nextElement();
                    if (SecurityConstants.HEADER_CORRELATION_ID.equalsIgnoreCase(headerName)) {
                        hasCorrelationHeader = true;
                    }
                    names.add(headerName);
                }
            }
            if (!hasCorrelationHeader) {
                names.add(SecurityConstants.HEADER_CORRELATION_ID);
            }
            return Collections.enumeration(names);
        }
    }
}
