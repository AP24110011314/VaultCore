package com.vaultcore.wallet.controller;

import com.vaultcore.wallet.support.AbstractIntegrationTest;
import jakarta.servlet.Filter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApiHardeningTest extends AbstractIntegrationTest {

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
                String cls = f.getClass().getName();
                if (!cls.contains("FilterChainProxy") && !cls.contains("DelegatingFilterProxy")) {
                    builder.addFilters(f);
                }
            }
        }
        mockMvc = builder.build();
    }

    @Test
    void oversizedRequestBodyIsRejectedCleanlyWith413() throws Exception {
        String largePadding = "Z".repeat(100_000);
        String payload = "{\"type\":\"TOPUP\",\"email\":\"aditisingh@gmail.com\",\"assetCode\":\"GOLD_COINS\",\"amount\":10,\"idempotencyKey\":\"k1\",\"pad\":\""
                + largePadding + "\"}";

        mockMvc.perform(post("/api/v1/transactions")
                .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.error", is("Payload Too Large")))
                .andExpect(jsonPath("$.message", notNullValue()))
                .andExpect(jsonPath("$.timestamp", notNullValue()));
    }

    @Test
    void unknownApiEndpointReturnsSharedJson404() throws Exception {
        mockMvc.perform(get("/api/v1/does-not-exist")
                .with(httpBasic("aditisingh@gmail.com", "VaultCoreUser!2026")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error", is("Not Found")))
                .andExpect(jsonPath("$.timestamp", notNullValue()));
    }

    @Test
    void clientScriptEscapesOutcomeMessageAndAvoidsUnsafeQuerySelector() throws Exception {
        String js = Files.readString(Path.of("src/main/resources/static/js/vaultcore.js"), StandardCharsets.UTF_8);
        assertThat(js).doesNotContain("querySelector(`option[value=\"${savedEmail}\"]`)");
        assertThat(js).contains("<div>${escapeHtml(message)}</div>");
    }
}
