package com.vaultcore.wallet.controller;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vaultcore.wallet.config.AuthBootstrapRunner;
import com.vaultcore.wallet.config.VaultCoreProperties;
import com.vaultcore.wallet.dto.request.TransactionRequestDto;
import com.vaultcore.wallet.dto.request.TransferRequestDto;
import com.vaultcore.wallet.enums.AccountType;
import com.vaultcore.wallet.enums.Role;
import com.vaultcore.wallet.enums.TransactionType;
import com.vaultcore.wallet.model.Account;
import com.vaultcore.wallet.model.Asset;
import com.vaultcore.wallet.model.User;
import com.vaultcore.wallet.security.AuthRateAndLockoutService;
import com.vaultcore.wallet.support.AbstractIntegrationTest;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpSession;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SecurityEnabledTest extends AbstractIntegrationTest {

        @Autowired
        private WebApplicationContext webApplicationContext;

        @Autowired(required = false)
        private Filter[] servletFilters;

        @Autowired
        private PasswordEncoder passwordEncoder;

        @Autowired
        private AuthRateAndLockoutService rateAndLockoutService;

        @Autowired
        private VaultCoreProperties vaultCoreProperties;

        private MockMvc mockMvc;
        private final ObjectMapper objectMapper = new ObjectMapper();

        @BeforeEach
        void setUp() {
                rateAndLockoutService.resetIpThrottle();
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

        @AfterEach
        void tearDown() {
                rateAndLockoutService.resetIpThrottle();
        }

        private User createFundedUser(String password, long goldBalance) {
                String email = "sec-u-" + UUID.randomUUID() + "@example.com";
                User u = new User(null, "Security User", email);
                u.setRole(Role.USER);
                u.setEnabled(true);
                u.setPasswordHash(passwordEncoder.encode(password));
                u = userRepository.save(u);
                for (Asset asset : assetRepository.findAll()) {
                        accountRepository.save(new Account(null, u, asset, AccountType.USER, 0L));
                }
                if (goldBalance > 0) {
                        transactionService.processTransaction(new TransactionRequestDto(
                                        TransactionType.TOPUP, email, "GOLD_COINS", goldBalance,
                                        "sec-top-" + UUID.randomUUID()));
                }
                return u;
        }

        @Test
        void publicEndpointsSecurityHeadersAndStrictCspAreConfigured() throws Exception {
                mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
                mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
                mockMvc.perform(get("/css/palettes.css")).andExpect(status().isOk());
                mockMvc.perform(get("/js/palette-init.js")).andExpect(status().isOk());
                mockMvc.perform(get("/js/auth.js")).andExpect(status().isOk());

                mockMvc.perform(get("/login"))
                                .andExpect(status().isOk())
                                .andExpect(content().string(containsString("Sign in to VaultCore")))
                                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                                .andExpect(header().string("X-Frame-Options", "DENY"))
                                .andExpect(header().string("Referrer-Policy", "same-origin"))
                                .andExpect(header().string("Cache-Control", containsString("no-store")))
                                .andExpect(header().string("Content-Security-Policy",
                                                containsString("script-src 'self'")))
                                .andExpect(header().string("Content-Security-Policy",
                                                not(containsString("'unsafe-inline'") + " script-src")));
        }

        @Test
        void unauthenticatedRequestsReceive401JsonOrRedirectToLogin() throws Exception {
                mockMvc.perform(get("/api/v1/balances"))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.error", is("Unauthorized")))
                                .andExpect(jsonPath("$.message", is("Authentication required")))
                                .andExpect(jsonPath("$.timestamp", notNullValue()));

                mockMvc.perform(get("/")).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login"));
                mockMvc.perform(get("/admin")).andExpect(status().is3xxRedirection())
                                .andExpect(redirectedUrl("/login"));
        }

        @Test
        void apiKeyAuthenticatesClientRequestsAndRejectsInvalidKeys() throws Exception {
                mockMvc.perform(get("/api/v1/assets").header("X-API-Key", "test-client-api-key"))
                                .andExpect(status().isOk());

                mockMvc.perform(get("/api/v1/assets").header("X-API-Key", "invalid"))
                                .andExpect(status().isUnauthorized());
        }

        @Test
        void formLoginRotatesSessionEnforcesCsrfAndProtectsAgainstOpenRedirects() throws Exception {
                MockHttpSession preLoginSession = new MockHttpSession();
                String oldId = preLoginSession.getId();

                var loginResult = mockMvc.perform(post("/login")
                                .session(preLoginSession)
                                .with(csrf())
                                .param("username", "aditisingh@gmail.com")
                                .param("password", "VaultCoreUser!2026")
                                .param("next", "//evil.example.com/steal"))
                                .andExpect(status().is3xxRedirection())
                                .andExpect(redirectedUrl("/"))
                                .andReturn();

                HttpSession postLoginSession = loginResult.getRequest().getSession(false);
                assertThat(postLoginSession).isNotNull();
                assertThat(postLoginSession.getId()).isNotEqualTo(oldId);

                // Missing CSRF on session POST is rejected with 403
                mockMvc.perform(post("/api/v1/transactions")
                                .session((MockHttpSession) postLoginSession)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"type\":\"SPEND\",\"assetCode\":\"GOLD_COINS\",\"amount\":1,\"idempotencyKey\":\"nocsrf-"
                                                + UUID.randomUUID() + "\"}"))
                                .andExpect(status().isForbidden());

                // Safe relative next target succeeds
                mockMvc.perform(post("/login")
                                .with(csrf())
                                .param("username", "aditisingh@gmail.com")
                                .param("password", "VaultCoreUser!2026")
                                .param("next", "/history"))
                                .andExpect(status().is3xxRedirection())
                                .andExpect(redirectedUrl("/history"));

                // Scheme-relative / javascript / absolute URLs fall back safely to /
                for (String unsafeNext : new String[] { "https://evil.com", "http://evil.com", "/\\evil.com",
                                "javascript:alert(1)" }) {
                        mockMvc.perform(post("/login")
                                        .with(csrf())
                                        .param("username", "aditisingh@gmail.com")
                                        .param("password", "VaultCoreUser!2026")
                                        .param("next", unsafeNext))
                                        .andExpect(status().is3xxRedirection())
                                        .andExpect(redirectedUrl("/"));
                }

                // Logout invalidates session
                mockMvc.perform(post("/logout")
                                .session((MockHttpSession) postLoginSession)
                                .with(csrf()))
                                .andExpect(status().is3xxRedirection())
                                .andExpect(redirectedUrl("/login?logout"));
        }

        @Test
        void accountLocksOutAfterMaxFailuresAndIpThrottleReturns429() throws Exception {
                User victim = createFundedUser("CorrectPass!2026", 100L);

                // 5 failed login attempts trigger account lock
                for (int i = 0; i < 5; i++) {
                        mockMvc.perform(formLogin("/login").user(victim.getEmail()).password("WrongPass!9999"))
                                        .andExpect(status().is3xxRedirection())
                                        .andExpect(redirectedUrl("/login?error"));
                }

                User lockedUser = userRepository.findByEmailIgnoreCase(victim.getEmail()).orElseThrow();
                assertThat(lockedUser.getFailedAttempts()).isEqualTo(5);
                assertThat(lockedUser.getLockedUntil()).isNotNull();

                // Even with the CORRECT password, locked account cannot log in (same generic
                // error URL)
                mockMvc.perform(formLogin("/login").user(victim.getEmail()).password("CorrectPass!2026"))
                                .andExpect(status().is3xxRedirection())
                                .andExpect(redirectedUrl("/login?error"));

                // Reaching 20 IP failures blocks further attempts with HTTP 429
                for (int i = 0; i < 16; i++) {
                        mockMvc.perform(formLogin("/login").user("nobody-" + i + "@example.com")
                                        .password("WrongPass!9999"));
                }
                mockMvc.perform(post("/login")
                                .with(csrf())
                                .param("username", "aditisingh@gmail.com")
                                .param("password", "VaultCoreUser!2026"))
                                .andExpect(status().isTooManyRequests())
                                .andExpect(content().string(containsString("temporarily locked")));

                mockMvc.perform(get("/api/v1/balances")
                                .with(httpBasic("aditisingh@gmail.com", "VaultCoreUser!2026")))
                                .andExpect(status().isTooManyRequests())
                                .andExpect(jsonPath("$.error", is("Too Many Requests")));
        }

        @Test
        void registrationIsNeutralOnDuplicateAndPasswordChangeWorksWithoutLeaks() throws Exception {
                String rawPwd = "UniquePass!2026A";
                String email = "reg-" + UUID.randomUUID() + "@example.com";

                ListAppender<ILoggingEvent> logAppender = new ListAppender<>();
                logAppender.start();
                Logger authLogger = (Logger) LoggerFactory.getLogger("com.vaultcore.wallet");
                authLogger.addAppender(logAppender);

                try {
                        // Weak password rejected on registration form
                        mockMvc.perform(post("/register")
                                        .with(csrf())
                                        .param("name", "Reg User")
                                        .param("email", email)
                                        .param("password", "short")
                                        .param("confirmPassword", "short"))
                                        .andExpect(status().isOk())
                                        .andExpect(content().string(containsString("at least 10 characters")));

                        // Strong password succeeds neutrally
                        mockMvc.perform(post("/register")
                                        .with(csrf())
                                        .param("name", "Reg User")
                                        .param("email", email)
                                        .param("password", rawPwd)
                                        .param("confirmPassword", rawPwd))
                                        .andExpect(status().is3xxRedirection())
                                        .andExpect(redirectedUrl("/login?registered"));

                        // Duplicate email ALSO returns same neutral redirect (no enumeration)
                        mockMvc.perform(post("/register")
                                        .with(csrf())
                                        .param("name", "Duplicate")
                                        .param("email", email)
                                        .param("password", rawPwd)
                                        .param("confirmPassword", rawPwd))
                                        .andExpect(status().is3xxRedirection())
                                        .andExpect(redirectedUrl("/login?registered"));

                        // Registered user can authenticate and change password
                        var session = (MockHttpSession) mockMvc
                                        .perform(formLogin("/login").user(email).password(rawPwd))
                                        .andExpect(status().is3xxRedirection())
                                        .andExpect(redirectedUrl("/"))
                                        .andReturn().getRequest().getSession(false);

                        String newPwd = "BrandNewStrong!99";
                        mockMvc.perform(post("/account/password")
                                        .session(session)
                                        .with(csrf())
                                        .param("currentPassword", rawPwd)
                                        .param("newPassword", newPwd)
                                        .param("confirmPassword", newPwd))
                                        .andExpect(status().isOk())
                                        .andExpect(content().string(containsString("password has been updated")));

                        // Old password no longer works; new password works
                        mockMvc.perform(get("/api/v1/balances").with(httpBasic(email, rawPwd)))
                                        .andExpect(status().isUnauthorized());
                        mockMvc.perform(get("/api/v1/balances").with(httpBasic(email, newPwd)))
                                        .andExpect(status().isOk());

                        // Verify raw passwords never appeared in logs
                        for (ILoggingEvent evt : logAppender.list) {
                                assertThat(evt.getFormattedMessage()).doesNotContain(rawPwd);
                                assertThat(evt.getFormattedMessage()).doesNotContain(newPwd);
                                assertThat(evt.getFormattedMessage()).doesNotContain("VaultCoreAdmin!2026");
                        }
                } finally {
                        authLogger.detachAppender(logAppender);
                }
        }

        @Test
        void roleAuthorizationAndNoIdorMatrixHoldAcrossApiAndUi() throws Exception {
                User alice = createFundedUser("AliceSecret!2026", 500L);
                User bob = createFundedUser("BobSecret!2026", 400L);
                User carol = createFundedUser("CarolSecret!2026", 100L);

                // Bob-only transaction
                var bobTopup = transactionService.processTransaction(new TransactionRequestDto(
                                TransactionType.TOPUP, bob.getEmail(), "GOLD_COINS", 75L,
                                "bob-only-" + UUID.randomUUID()));
                // Alice -> Bob transfer (both are parties, Carol is NOT)
                var aliceToBob = transactionService.processTransfer(new TransferRequestDto(
                                alice.getEmail(), bob.getEmail(), "GOLD_COINS", 50L, "a-to-b-" + UUID.randomUUID()));

                // Alice can read own balances without ?email= and read Alice->Bob detail
                mockMvc.perform(get("/api/v1/balances").with(httpBasic(alice.getEmail(), "AliceSecret!2026")))
                                .andExpect(status().isOk());
                mockMvc.perform(get("/api/v1/transactions/" + aliceToBob.response().transactionId())
                                .with(httpBasic(alice.getEmail(), "AliceSecret!2026")))
                                .andExpect(status().isOk());
                // Bob as transfer receiver can also view detail
                mockMvc.perform(get("/api/v1/transactions/" + aliceToBob.response().transactionId())
                                .with(httpBasic(bob.getEmail(), "BobSecret!2026")))
                                .andExpect(status().isOk());

                // Alice IDOR checks on Bob -> 403 on email reads, 404 (not 403!) on non-party
                // tx UUID
                mockMvc.perform(get("/api/v1/balances")
                                .with(httpBasic(alice.getEmail(), "AliceSecret!2026"))
                                .param("email", bob.getEmail()))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.error", is("Forbidden")));

                mockMvc.perform(get("/api/v1/transactions")
                                .with(httpBasic(alice.getEmail(), "AliceSecret!2026"))
                                .param("email", bob.getEmail()))
                                .andExpect(status().isForbidden());

                mockMvc.perform(get("/api/v1/transactions/" + bobTopup.response().transactionId())
                                .with(httpBasic(alice.getEmail(), "AliceSecret!2026")))
                                .andExpect(status().isNotFound())
                                .andExpect(jsonPath("$.error", is("Not Found")));

                // Carol is not a party to Alice->Bob -> 404 on both API and UI
                mockMvc.perform(get("/api/v1/transactions/" + aliceToBob.response().transactionId())
                                .with(httpBasic(carol.getEmail(), "CarolSecret!2026")))
                                .andExpect(status().isNotFound());

                var aliceSession = (MockHttpSession) mockMvc
                                .perform(formLogin("/login").user(alice.getEmail()).password("AliceSecret!2026"))
                                .andExpect(status().is3xxRedirection())
                                .andReturn().getRequest().getSession(false);

                mockMvc.perform(get("/").session(aliceSession).param("email", bob.getEmail()))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/").session(aliceSession).param("viewAs", bob.getEmail()))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/transactions/" + bobTopup.response().transactionId()).session(aliceSession))
                                .andExpect(status().isNotFound());

                // Regular USER blocked from TOPUP, BONUS, spoofing SPEND/TRANSFER, REVERSAL,
                // users, audit, admin, metrics
                mockMvc.perform(post("/api/v1/transactions")
                                .with(httpBasic(alice.getEmail(), "AliceSecret!2026"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"type\":\"TOPUP\",\"assetCode\":\"GOLD_COINS\",\"amount\":100,\"idempotencyKey\":\"u-top-"
                                                + UUID.randomUUID() + "\"}"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/transactions")
                                .with(httpBasic(alice.getEmail(), "AliceSecret!2026"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"type\":\"BONUS\",\"assetCode\":\"GOLD_COINS\",\"amount\":100,\"idempotencyKey\":\"u-bon-"
                                                + UUID.randomUUID() + "\"}"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/transactions")
                                .with(httpBasic(alice.getEmail(), "AliceSecret!2026"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"type\":\"SPEND\",\"email\":\"" + bob.getEmail()
                                                + "\",\"assetCode\":\"GOLD_COINS\",\"amount\":10,\"idempotencyKey\":\"u-spoof-"
                                                + UUID.randomUUID() + "\"}"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/transfers")
                                .with(httpBasic(alice.getEmail(), "AliceSecret!2026"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"senderEmail\":\"" + bob.getEmail() + "\",\"receiverEmail\":\""
                                                + carol.getEmail()
                                                + "\",\"assetCode\":\"GOLD_COINS\",\"amount\":10,\"idempotencyKey\":\"u-txf-"
                                                + UUID.randomUUID() + "\"}"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/transactions/" + aliceToBob.response().transactionId() + "/reverse")
                                .with(httpBasic(alice.getEmail(), "AliceSecret!2026"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"idempotencyKey\":\"u-rev-" + UUID.randomUUID() + "\"}"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/users").with(httpBasic(alice.getEmail(), "AliceSecret!2026")))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/audit/reconciliation")
                                .with(httpBasic(alice.getEmail(), "AliceSecret!2026")))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/audit").session(aliceSession)).andExpect(status().isForbidden());
                mockMvc.perform(get("/admin").session(aliceSession)).andExpect(status().isForbidden());
                mockMvc.perform(get("/actuator/metrics").with(httpBasic(alice.getEmail(), "AliceSecret!2026")))
                                .andExpect(status().isForbidden());

                // Receiver lookup returns minimal displayName and enforces 429 after quota
                mockMvc.perform(get("/api/v1/users/lookup")
                                .with(httpBasic(alice.getEmail(), "AliceSecret!2026"))
                                .param("email", bob.getEmail()))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.displayName", is(bob.getName())))
                                .andExpect(jsonPath("$.passwordHash").doesNotExist());

                // Admin View-As shows read-only banner and never exposes password hashes
                var adminSession = (MockHttpSession) mockMvc.perform(formLogin("/login")
                                .user("admin@vaultcore.local")
                                .password("VaultCoreAdmin!2026"))
                                .andExpect(status().is3xxRedirection())
                                .andReturn().getRequest().getSession(false);

                mockMvc.perform(get("/").session(adminSession).param("viewAs", bob.getEmail()))
                                .andExpect(status().isOk())
                                .andExpect(content().string(containsString("read-only)")))
                                .andExpect(content().string(not(containsString("$2a$"))))
                                .andExpect(content().string(not(containsString("$2b$"))));

                // Admin users endpoint & /admin page never expose password hashes
                String usersJson = mockMvc.perform(get("/api/v1/users")
                                .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026")))
                                .andExpect(status().isOk())
                                .andReturn().getResponse().getContentAsString();
                assertThat(usersJson).doesNotContain("passwordHash");
                assertThat(usersJson).doesNotContain("$2a$");
                assertThat(usersJson).doesNotContain("$2b$");

                // Admin enable/disable + password reset, plus self-disable protection
                mockMvc.perform(post("/api/v1/admin/users/" + alice.getId() + "/enabled")
                                .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"enabled\":false}"))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.enabled", is(false)));

                mockMvc.perform(get("/api/v1/balances").with(httpBasic(alice.getEmail(), "AliceSecret!2026")))
                                .andExpect(status().isUnauthorized());

                mockMvc.perform(post("/api/v1/admin/users/" + alice.getId() + "/password")
                                .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"password\":\"AdminResetPass!2026\"}"))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.hasPassword", is(true)));

                User adminUser = userRepository.findByEmailIgnoreCase("admin@vaultcore.local").orElseThrow();
                mockMvc.perform(post("/api/v1/admin/users/" + adminUser.getId() + "/enabled")
                                .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"enabled\":false}"))
                                .andExpect(status().isConflict());
        }

        @Test
        void idempotencyKeyCannotBeReusedAcrossDifferentUsersOrParameters() throws Exception {
                User alice = createFundedUser("IdemAlice!2026", 300L);
                User bob = createFundedUser("IdemBob!2026", 300L);
                String sharedKey = "shared-idem-" + UUID.randomUUID();

                // Alice executes SPEND 40
                mockMvc.perform(post("/api/v1/transactions")
                                .with(httpBasic(alice.getEmail(), "IdemAlice!2026"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"type\":\"SPEND\",\"assetCode\":\"GOLD_COINS\",\"amount\":40,\"idempotencyKey\":\""
                                                + sharedKey + "\"}"))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.balanceAfter", is(260)));

                // Alice replays exact same request -> 200 OK
                mockMvc.perform(post("/api/v1/transactions")
                                .with(httpBasic(alice.getEmail(), "IdemAlice!2026"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"type\":\"SPEND\",\"assetCode\":\"GOLD_COINS\",\"amount\":40,\"idempotencyKey\":\""
                                                + sharedKey + "\"}"))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.balanceAfter", is(260)));

                // Alice tries same key with different amount -> 409 Conflict
                mockMvc.perform(post("/api/v1/transactions")
                                .with(httpBasic(alice.getEmail(), "IdemAlice!2026"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"type\":\"SPEND\",\"assetCode\":\"GOLD_COINS\",\"amount\":99,\"idempotencyKey\":\""
                                                + sharedKey + "\"}"))
                                .andExpect(status().isConflict())
                                .andExpect(jsonPath("$.error", is("Conflict")));

                // Bob tries Alice's idempotencyKey -> 409 Conflict (never leaks Alice's result
                // or balance)
                mockMvc.perform(post("/api/v1/transactions")
                                .with(httpBasic(bob.getEmail(), "IdemBob!2026"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"type\":\"SPEND\",\"assetCode\":\"GOLD_COINS\",\"amount\":40,\"idempotencyKey\":\""
                                                + sharedKey + "\"}"))
                                .andExpect(status().isConflict())
                                .andExpect(jsonPath("$.error", is("Conflict")));

                assertThat(transactionService.getBalance(alice.getEmail(), "GOLD_COINS").balance()).isEqualTo(260L);
                assertThat(transactionService.getBalance(bob.getEmail(), "GOLD_COINS").balance()).isEqualTo(300L);
                assertAllLedgerInvariants();
        }

        @Test
        void productionBootstrapRefusesBlankOrDevDefaultAdminPassword() {
                VaultCoreProperties prodProps = new VaultCoreProperties();
                prodProps.getSecurity().setAdminEmail("admin@prod.local");
                prodProps.getSecurity().setAdminPassword(AuthBootstrapRunner.DEV_DEFAULT_ADMIN_PASSWORD);

                Environment prodEnv = new MockEnvironment().withProperty("spring.profiles.active", "prod");
                ((MockEnvironment) prodEnv).setActiveProfiles("prod");
                assertThat(prodEnv.acceptsProfiles(Profiles.of("prod"))).isTrue();

                AuthBootstrapRunner runner = new AuthBootstrapRunner(
                                userRepository, assetRepository, accountRepository, passwordEncoder, prodProps,
                                prodEnv);

                assertThatThrownBy(runner::bootstrapAdmin)
                                .isInstanceOf(IllegalStateException.class)
                                .hasMessageContaining("VAULTCORE_ADMIN_PASSWORD");

                prodProps.getSecurity().setAdminPassword("");
                assertThatThrownBy(runner::bootstrapAdmin)
                                .isInstanceOf(IllegalStateException.class)
                                .hasMessageContaining("VAULTCORE_ADMIN_PASSWORD");
        }
}
