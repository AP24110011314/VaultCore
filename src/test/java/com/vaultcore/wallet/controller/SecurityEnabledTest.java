package com.vaultcore.wallet.controller;

import com.vaultcore.wallet.support.AbstractWalletTestSupport;
import jakarta.servlet.Filter;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "vaultcore.security.enabled=true",
        "vaultcore.security.admin-username=admin",
        "vaultcore.security.admin-password=test-admin-secret",
        "vaultcore.security.client-api-key=test-client-key"
})
class SecurityEnabledTest extends AbstractWalletTestSupport {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired(required = false)
    private Filter[] servletFilters;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        var builder = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity());
        if (servletFilters != null) {
            for (Filter f : servletFilters) {
                if (!f.getClass().getName().contains("springSecurityFilterChain")) {
                    builder.addFilters(f);
                }
            }
        }
        mockMvc = builder.build();
    }

    @Test
    void publicEndpointsHealthSwaggerLoginAndAssetsRemainAccessible() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
        mockMvc.perform(get("/css/vaultcore.css")).andExpect(status().isOk());
        mockMvc.perform(get("/login")).andExpect(status().isOk())
                .andExpect(content().string(containsString("VaultCore Sign In")));
    }

    @Test
    void unauthenticatedApiReturns401JsonAndUiRedirectsToLogin() throws Exception {
        mockMvc.perform(get("/api/v1/balances").param("email", "aditisingh@gmail.com"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error", is("Unauthorized")))
                .andExpect(jsonPath("$.message", is("Authentication required")))
                .andExpect(jsonPath("$.timestamp", notNullValue()));

        mockMvc.perform(get("/admin"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    void clientApiKeyAllowsTransactionsAndBlocksAdminEndpointsWith403() throws Exception {
        String key = "sec-client-" + UUID.randomUUID();
        mockMvc.perform(post("/api/v1/transactions")
                        .header("X-API-Key", "test-client-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"TOPUP\",\"email\":\"aditisingh@gmail.com\",\"assetCode\":\"GOLD_COINS\",\"amount\":10,\"idempotencyKey\":\"" + key + "\"}"))
                .andExpect(status().isCreated());

        // Wrong API key -> 401
        mockMvc.perform(get("/api/v1/balances")
                        .header("X-API-Key", "wrong-key")
                        .param("email", "aditisingh@gmail.com"))
                .andExpect(status().isUnauthorized());

        // CLIENT cannot call admin endpoints -> 403 JSON
        mockMvc.perform(post("/api/v1/admin/users")
                        .header("X-API-Key", "test-client-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Test\",\"email\":\"sec@example.com\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error", is("Forbidden")));

        mockMvc.perform(get("/api/v1/audit/reconciliation")
                        .header("X-API-Key", "test-client-key"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error", is("Forbidden")));

        mockMvc.perform(get("/actuator/metrics")
                        .header("X-API-Key", "test-client-key"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCredentialsAndFormLoginWithCsrfWork() throws Exception {
        // Admin HTTP Basic on admin API & metrics
        mockMvc.perform(get("/actuator/metrics")
                        .with(httpBasic("admin", "test-admin-secret")))
                .andExpect(status().isOk());

        String email = "sec-adm-" + UUID.randomUUID() + "@example.com";
        // Missing CSRF with HTTP Basic sessionless? Note: HTTP Basic without X-API-Key triggers CSRF unless session/stateless or with(csrf())
        mockMvc.perform(post("/api/v1/admin/users")
                        .with(httpBasic("admin", "test-admin-secret"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Sec Admin Created\",\"email\":\"" + email + "\"}"))
                .andExpect(status().isCreated());

        // Missing CSRF token on UI session POST is rejected with 403
        var session = mockMvc.perform(formLogin("/login").user("admin").password("test-admin-secret"))
                .andExpect(status().is3xxRedirection())
                .andReturn().getRequest().getSession();

        mockMvc.perform(get("/admin").session((org.springframework.mock.web.MockHttpSession) session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Admin Setup")));

        mockMvc.perform(post("/api/v1/admin/users")
                        .session((org.springframework.mock.web.MockHttpSession) session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"No Csrf\",\"email\":\"nocsrf@example.com\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/admin/users")
                        .session((org.springframework.mock.web.MockHttpSession) session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"With Csrf\",\"email\":\"withcsrf-" + UUID.randomUUID() + "@example.com\"}"))
                .andExpect(status().isCreated());
    }
}
