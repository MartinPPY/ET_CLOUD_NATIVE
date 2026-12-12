package com.ET.Administrador;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ET.Administrador.client.SalesCrudClient;
import com.ET.Administrador.dto.StoreDto;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest(properties = "app.auth.mode=entra")
class EntraSecurityModeTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private SalesCrudClient salesCrudClient;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    void entraScpClaimGrantsReadAccessAndBlocksWriteAccess() throws Exception {
        Jwt readOnlyJwt = Jwt.withTokenValue("entra-read-token")
                .header("alg", "RS256")
                .subject("entra-user-123")
                .claim("scp", "Sales.Read")
                .issuedAt(Instant.now().minusSeconds(30))
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();

        when(jwtDecoder.decode("entra-read-token")).thenReturn(readOnlyJwt);
        when(salesCrudClient.getStores(anyString()))
                .thenReturn(List.of(new StoreDto("store-scl-01", "Santiago Centro")));

        mockMvc.perform(get("/stores")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer entra-read-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("store-scl-01"));

        String payload = """
                {
                  "storeId": "store-scl-01",
                  "items": [{ "productId": "p-001", "quantity": 1 }]
                }
                """;

        mockMvc.perform(post("/sales")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer entra-read-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void missingTokenInEntraModeReturns401Json() throws Exception {
        mockMvc.perform(get("/stores"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        verifyNoInteractions(salesCrudClient);
    }
}
