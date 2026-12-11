package com.ET.Administrador.security;

import java.util.List;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

public class AudienceValidator implements OAuth2TokenValidator<Jwt> {

    private static final String API_PREFIX = "api://";
    private static final OAuth2Error INVALID_AUDIENCE = new OAuth2Error(
            "invalid_token",
            "The required audience is missing",
            null
    );

    private final String expectedAudience;
    private final String alternateAudience;

    public AudienceValidator(String expectedAudience) {
        this.expectedAudience = expectedAudience.trim();
        if (this.expectedAudience.startsWith(API_PREFIX)) {
            this.alternateAudience = this.expectedAudience.substring(API_PREFIX.length());
        } else {
            this.alternateAudience = API_PREFIX + this.expectedAudience;
        }
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        List<String> audiences = jwt.getAudience();
        if (audiences != null && audiences.stream()
                .anyMatch(aud -> expectedAudience.equals(aud) || alternateAudience.equals(aud))) {
            return OAuth2TokenValidatorResult.success();
        }
        return OAuth2TokenValidatorResult.failure(INVALID_AUDIENCE);
    }
}
