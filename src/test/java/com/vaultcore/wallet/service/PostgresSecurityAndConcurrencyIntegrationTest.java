package com.vaultcore.wallet.service;

import com.vaultcore.wallet.dto.request.TransactionRequestDto;
import com.vaultcore.wallet.enums.AccountType;
import com.vaultcore.wallet.enums.Role;
import com.vaultcore.wallet.enums.TransactionType;
import com.vaultcore.wallet.exception.ConflictException;
import com.vaultcore.wallet.model.Account;
import com.vaultcore.wallet.model.Asset;
import com.vaultcore.wallet.model.User;
import com.vaultcore.wallet.security.AuthRateAndLockoutService;
import com.vaultcore.wallet.support.AbstractPostgresIntegrationTest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIf("com.vaultcore.wallet.support.PostgresTestContainerSupport#isDockerAvailable")
class PostgresSecurityAndConcurrencyIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AuthRateAndLockoutService rateAndLockoutService;

    private User createPgUser(String rawPassword, long goldBalance) {
        String email = "pg-sec-" + UUID.randomUUID() + "@example.com";
        User u = new User(null, "PG Auth User", email);
        u.setRole(Role.USER);
        u.setEnabled(true);
        u.setPasswordHash(passwordEncoder.encode(rawPassword));
        u = userRepository.save(u);
        Asset gold = assetRepository.findByCode("GOLD_COINS").orElseThrow();
        accountRepository.save(new Account(null, u, gold, AccountType.USER, 0L));
        if (goldBalance > 0) {
            transactionService.processTransaction(new TransactionRequestDto(
                    TransactionType.TOPUP, email, "GOLD_COINS", goldBalance, "pg-top-" + UUID.randomUUID()));
        }
        return u;
    }

    @Test
    void flywayV3AuthColumnsLockoutAndNoIdorHoldOnPostgres16() throws Exception {
        rateAndLockoutService.resetIpThrottle();
        Integer colCount = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM information_schema.columns
                WHERE table_name = 'users'
                  AND column_name IN ('password_hash', 'role', 'enabled', 'failed_attempts', 'locked_until', 'last_login_at')
                """,
                Integer.class
        );
        assertThat(colCount).isEqualTo(6);

        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        User alice = createPgUser("PgAlicePass!2026", 200L);
        User bob = createPgUser("PgBobPass!2026", 150L);

        // No-IDOR on PostgreSQL
        mockMvc.perform(get("/api/v1/balances")
                        .with(httpBasic(alice.getEmail(), "PgAlicePass!2026"))
                        .param("email", bob.getEmail()))
                .andExpect(status().isForbidden());

        // DB-backed failed attempts + lockout reset on success
        mockMvc.perform(formLogin("/login").user(alice.getEmail()).password("Wrong!"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?error"));
        User afterFail = userRepository.findByEmailIgnoreCase(alice.getEmail()).orElseThrow();
        assertThat(afterFail.getFailedAttempts()).isEqualTo(1);

        mockMvc.perform(formLogin("/login").user(alice.getEmail()).password("PgAlicePass!2026"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));
        User afterSuccess = userRepository.findByEmailIgnoreCase(alice.getEmail()).orElseThrow();
        assertThat(afterSuccess.getFailedAttempts()).isEqualTo(0);
        assertThat(afterSuccess.getLastLoginAt()).isNotNull();
    }

    @Test
    void concurrentIdempotencyOwnershipRaceAcrossTenThreadsPreservesInvariantsOnPostgres16() throws Exception {
        User alice = createPgUser("RaceAlice!2026", 500L);
        User bob = createPgUser("RaceBob!2026", 500L);

        String sharedKey = "pg-race-key-" + UUID.randomUUID();
        int threads = 10;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<String> outcomes = Collections.synchronizedList(new ArrayList<>());

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        for (int i = 0; i < threads; i++) {
            final boolean isAlice = (i % 2 == 0);
            final String actor = isAlice ? alice.getEmail() : bob.getEmail();
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    TransactionResult res = transactionService.processTransaction(new TransactionRequestDto(
                            TransactionType.SPEND, actor, "GOLD_COINS", 25L, sharedKey));
                    outcomes.add((isAlice ? "ALICE:" : "BOB:") + (res.replayed() ? "REPLAY" : "CREATED"));
                } catch (ConflictException ex) {
                    outcomes.add((isAlice ? "ALICE:" : "BOB:") + "CONFLICT");
                } catch (Exception ex) {
                    outcomes.add("ERR:" + ex.getClass().getSimpleName() + ":" + ex.getMessage());
                }
            });
        }

        ready.await(10, TimeUnit.SECONDS);
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();

        long createdCount = outcomes.stream().filter(s -> s.endsWith(":CREATED")).count();
        long conflictCount = outcomes.stream().filter(s -> s.endsWith(":CONFLICT")).count();

        assertThat(createdCount).isEqualTo(1L);
        assertThat(conflictCount).isGreaterThanOrEqualTo(5L);
        assertThat(outcomes).noneMatch(s -> s.startsWith("ERR:"));

        long aliceBal = transactionService.getBalance(alice.getEmail(), "GOLD_COINS").balance();
        long bobBal = transactionService.getBalance(bob.getEmail(), "GOLD_COINS").balance();
        assertThat(aliceBal + bobBal).isEqualTo(975L);
        assertAllLedgerInvariants();
    }
}
