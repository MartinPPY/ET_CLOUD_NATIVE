package com.ET.Administrador.security;

public final class SecurityConstants {

    public static final String SCOPE_PREFIX = "SCOPE_";
    public static final String SCOPE_SALES_READ = SCOPE_PREFIX + "Sales.Read";
    public static final String SCOPE_SALES_WRITE = SCOPE_PREFIX + "Sales.Write";

    public static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";
    public static final String HEADER_CORRELATION_ID = "X-Correlation-Id";
    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_DEV_SCOPES = "X-Dev-Scopes";
    public static final String HEADER_DEV_USER = "X-Dev-User";

    private SecurityConstants() {
    }
}
