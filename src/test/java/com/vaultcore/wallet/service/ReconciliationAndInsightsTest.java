package com.vaultcore.wallet.service;

import com.vaultcore.wallet.dto.request.TransactionRequestDto;
import com.vaultcore.wallet.dto.response.ScheduledReconciliationStatusDto;
import com.vaultcore.wallet.enums.AccountType;
import com.vaultcore.wallet.enums.TransactionType;
import com.vaultcore.wallet.model.Account;
import com.vaultcore.wallet.model.Asset;
import com.vaultcore.wallet.model.User;
import com.vaultcore.wallet.support.AbstractIntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ReconciliationAndInsightsTest extends AbstractIntegrationTest {

    @Autowired
    private ReconciliationScheduler reconciliationScheduler;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Test
    void scheduledReconciliationDetectsCorruptedBalanceAndRestoresCleanState() throws Exception {
        // Clean run first
        ScheduledReconciliationStatusDto clean = reconciliationScheduler.runReconciliationCheck();
        assertThat(clean.passed()).isTrue();
        assertThat(clean.mismatchedAccountIds()).isEmpty();

        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        mockMvc.perform(get("/api/v1/audit/reconciliation")
                        .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastScheduledRun.passed", is(true)));

        mockMvc.perform(get("/audit")
                        .with(user("admin@vaultcore.local").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Scheduled Reconciliation")));

        // Deliberately corrupt an isolated test user's cached balance, test detection, then restore
        String email = "corrupt-" + UUID.randomUUID() + "@example.com";
        User user = userRepository.save(new User(null, "Corrupt Test", email));
        Asset gold = assetRepository.findByCode("GOLD_COINS").orElseThrow();
        Account account = accountRepository.save(new Account(null, user, gold, AccountType.USER, 999L));

        try {
            double beforeMismatches = meterRegistry.counter("vaultcore.reconciliation.mismatches").count();
            ScheduledReconciliationStatusDto detected = reconciliationScheduler.runReconciliationCheck();

            assertThat(detected.passed()).isFalse();
            assertThat(detected.mismatchedAccountIds()).contains(account.getId());
            assertThat(meterRegistry.counter("vaultcore.reconciliation.mismatches").count())
                    .isEqualTo(beforeMismatches + 1.0);
        } finally {
            // Restore clean balance so subsequent tests observe zero-sum invariant
            account.setBalance(0L);
            accountRepository.save(account);
            reconciliationScheduler.runReconciliationCheck();
        }
    }

    @Test
    void balanceHistoryEndpointAndDashboardSparklinesWork() throws Exception {
        String email = "spark-" + UUID.randomUUID() + "@example.com";
        User user = userRepository.save(new User(null, "Spark User", email));
        Asset gold = assetRepository.findByCode("GOLD_COINS").orElseThrow();
        accountRepository.save(new Account(null, user, gold, AccountType.USER, 0L));

        transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.TOPUP, email, "GOLD_COINS", 100L, "sp1-" + UUID.randomUUID()));
        Thread.sleep(5);
        transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.SPEND, email, "GOLD_COINS", 40L, "sp2-" + UUID.randomUUID()));
        Thread.sleep(5);
        transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.BONUS, email, "GOLD_COINS", 25L, "sp3-" + UUID.randomUUID()));

        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        mockMvc.perform(get("/api/v1/balances/history")
                        .with(user(email).roles("USER"))
                        .param("assetCode", "GOLD_COINS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].balanceAfter", is(100)))
                .andExpect(jsonPath("$[1].balanceAfter", is(60)))
                .andExpect(jsonPath("$[2].balanceAfter", is(85)));

        mockMvc.perform(get("/").with(user(email).roles("USER")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("sparkline-svg")))
                .andExpect(content().string(containsString("Recent Activity by Type")))
                .andExpect(content().string(containsString("balance trend over 3 entries")));
    }
}
