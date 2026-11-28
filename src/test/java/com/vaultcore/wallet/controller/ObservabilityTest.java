package com.vaultcore.wallet.controller;

import com.vaultcore.wallet.dto.request.TransactionRequestDto;
import com.vaultcore.wallet.enums.TransactionType;
import com.vaultcore.wallet.support.AbstractIntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.Filter;
import java.util.UUID;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ObservabilityTest extends AbstractIntegrationTest {

        @Autowired
        private WebApplicationContext webApplicationContext;

        @Autowired(required = false)
        private Filter[] servletFilters;

        @Autowired
        private MeterRegistry meterRegistry;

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
        void actuatorHealthAndMetricsEndpointsAreExposed() throws Exception {
                mockMvc.perform(get("/actuator/health"))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status", is("UP")))
                                .andExpect(jsonPath("$.components.db.status", is("UP")))
                                .andExpect(jsonPath("$.components.livenessState.status", is("UP")))
                                .andExpect(jsonPath("$.components.readinessState.status", is("UP")));

                mockMvc.perform(get("/actuator/metrics")
                                .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026")))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.names", notNullValue()));
        }

        @Test
        void requestIdCorrelationHeaderAndErrorBodyPropagate() throws Exception {
                String customReqId = "req-trace-12345";

                mockMvc.perform(get("/api/v1/assets")
                                .with(httpBasic("aditisingh@gmail.com", "VaultCoreUser!2026"))
                                .header("X-Request-Id", customReqId))
                                .andExpect(status().isOk())
                                .andExpect(header().string("X-Request-Id", customReqId));

                mockMvc.perform(get("/api/v1/balance")
                                .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026"))
                                .header("X-Request-Id", customReqId)
                                .param("email", "missing@example.com")
                                .param("assetCode", "GOLD_COINS"))
                                .andExpect(status().isNotFound())
                                .andExpect(header().string("X-Request-Id", customReqId))
                                .andExpect(jsonPath("$.requestId", is(customReqId)));

                mockMvc.perform(get("/api/v1/assets")
                                .with(httpBasic("aditisingh@gmail.com", "VaultCoreUser!2026")))
                                .andExpect(status().isOk())
                                .andExpect(header().exists("X-Request-Id"));
        }

        @Test
        void customMetricsTrackTransactionsReplaysRejectionsAndDuration() throws Exception {
                String key = "obs-topup-" + UUID.randomUUID();
                transactionService.processTransaction(new TransactionRequestDto(
                                TransactionType.TOPUP,
                                "aditisingh@gmail.com",
                                "GOLD_COINS",
                                10L,
                                key));
                transactionService.processTransaction(new TransactionRequestDto(
                                TransactionType.TOPUP,
                                "aditisingh@gmail.com",
                                "GOLD_COINS",
                                10L,
                                key));

                mockMvc.perform(post("/api/v1/transactions")
                                .with(httpBasic("aditisingh@gmail.com", "VaultCoreUser!2026"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"type\":\"SPEND\",\"assetCode\":\"DIAMONDS\",\"amount\":9999999,\"idempotencyKey\":\"obs-fail-"
                                                + UUID.randomUUID() + "\"}"))
                                .andExpect(status().isBadRequest());

                assertThat(meterRegistry.counter("vaultcore.transactions.total", "type", "TOPUP").count())
                                .isGreaterThanOrEqualTo(1.0);
                assertThat(meterRegistry.counter("vaultcore.transactions.replays", "type", "TOPUP").count())
                                .isGreaterThanOrEqualTo(1.0);
                assertThat(meterRegistry.counter("vaultcore.transactions.rejections", "reason", "insufficient_funds")
                                .count()).isGreaterThanOrEqualTo(1.0);
                assertThat(meterRegistry.timer("vaultcore.transactions.process.duration").count())
                                .isGreaterThanOrEqualTo(3L);
        }
}
