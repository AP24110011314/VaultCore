package com.vaultcore.wallet.controller;

import com.vaultcore.wallet.dto.request.TransactionRequestDto;
import com.vaultcore.wallet.enums.AccountType;
import com.vaultcore.wallet.enums.Role;
import com.vaultcore.wallet.enums.TransactionType;
import com.vaultcore.wallet.model.Account;
import com.vaultcore.wallet.model.Asset;
import com.vaultcore.wallet.model.User;
import com.vaultcore.wallet.support.AbstractIntegrationTest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

class UiControllerTest extends AbstractIntegrationTest {

    @Autowired
    private org.springframework.web.context.WebApplicationContext webApplicationContext;

    @Autowired
    private UiController uiController;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    private User createFreshTestUser() {
        String email = "ui-test-" + UUID.randomUUID() + "@example.com";
        User u = new User(null, "UI Test User", email);
        u.setRole(Role.USER);
        u.setEnabled(true);
        u = userRepository.save(u);
        Asset gold = assetRepository.findByCode("GOLD_COINS").orElseThrow();
        Asset diamonds = assetRepository.findByCode("DIAMONDS").orElseThrow();
        accountRepository.save(new Account(null, u, gold, AccountType.USER, 0L));
        accountRepository.save(new Account(null, u, diamonds, AccountType.USER, 0L));
        return u;
    }

    @Test
    void dashboardPageRendersSuccessfully() throws Exception {
        User testUser = createFreshTestUser();
        transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.TOPUP,
                testUser.getEmail(),
                "GOLD_COINS",
                120L,
                "ui-key-" + UUID.randomUUID()
        ));

        mockMvc.perform(get("/").with(user(testUser.getEmail()).roles("USER")))
                .andExpect(status().isOk())
                .andExpect(view().name("dashboard"))
                .andExpect(model().attributeExists("currentUser"))
                .andExpect(model().attributeExists("selectedUser"))
                .andExpect(model().attributeExists("balances"))
                .andExpect(model().attributeExists("recentTransactions"))
                .andExpect(model().attribute("activeNav", "dashboard"))
                .andExpect(content().string(containsString("VaultCore")))
                .andExpect(content().string(containsString("Wallet Overview")))
                .andExpect(content().string(containsString("<meta name=\"color-scheme\" content=\"light\">")))
                .andExpect(content().string(not(containsString("themeToggleBtn"))));
    }

    @Test
    void newTransactionPageRendersSuccessfullyForUserAndAdmin() throws Exception {
        User testUser = createFreshTestUser();

        // Regular USER sees Spend/Transfer & receiver lookup, no open user switcher
        mockMvc.perform(get("/transactions/new").with(user(testUser.getEmail()).roles("USER")))
                .andExpect(status().isOk())
                .andExpect(view().name("transaction-new"))
                .andExpect(model().attributeExists("assets"))
                .andExpect(model().attributeExists("transactionTypes"))
                .andExpect(model().attribute("activeNav", "new-transaction"))
                .andExpect(content().string(containsString("VaultCore")))
                .andExpect(content().string(containsString("Execute Transaction")))
                .andExpect(content().string(containsString("Credits are added to your wallet by an administrator")))
                .andExpect(content().string(containsString("segmented-control")))
                .andExpect(content().string(not(containsString("themeToggleBtn"))));

        // ADMIN sees Add credits & Bonus grant
        mockMvc.perform(get("/transactions/new").with(user("admin@vaultcore.local").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Add credits")))
                .andExpect(content().string(containsString("Bonus grant")));
    }

    @Test
    void historyPageRendersSuccessfullyWithPagination() throws Exception {
        User testUser = createFreshTestUser();
        for (int i = 0; i < 3; i++) {
            transactionService.processTransaction(new TransactionRequestDto(
                    TransactionType.TOPUP,
                    testUser.getEmail(),
                    "GOLD_COINS",
                    (long) (50 + i),
                    "hist-ui-" + i + "-" + UUID.randomUUID()
            ));
        }

        mockMvc.perform(get("/history")
                        .with(user(testUser.getEmail()).roles("USER"))
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(view().name("history"))
                .andExpect(model().attributeExists("transactions"))
                .andExpect(model().attribute("currentPage", 0))
                .andExpect(model().attribute("pageSize", 2))
                .andExpect(model().attribute("totalCount", 3L))
                .andExpect(model().attribute("totalPages", 2))
                .andExpect(model().attribute("hasPrev", false))
                .andExpect(model().attribute("hasNext", true))
                .andExpect(model().attribute("activeNav", "history"))
                .andExpect(content().string(containsString("VaultCore")))
                .andExpect(content().string(containsString("Transaction History")))
                .andExpect(content().string(containsString("<meta name=\"color-scheme\" content=\"light\">")))
                .andExpect(content().string(not(containsString("themeToggleBtn"))));
    }

    @Test
    void auditPageRendersSuccessfullyForAdmin() throws Exception {
        mockMvc.perform(get("/audit").with(user("admin@vaultcore.local").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(view().name("audit"))
                .andExpect(model().attributeExists("audit"))
                .andExpect(model().attribute("activeNav", "audit"))
                .andExpect(content().string(containsString("VaultCore")))
                .andExpect(content().string(containsString("Ledger Integrity")))
                .andExpect(content().string(containsString("<meta name=\"color-scheme\" content=\"light\">")))
                .andExpect(content().string(not(containsString("themeToggleBtn"))));
    }

    @Test
    void transactionDetailAndTransferModeRenderSuccessfully() throws Exception {
        User testUser = createFreshTestUser();
        var tx = transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.TOPUP,
                testUser.getEmail(),
                "GOLD_COINS",
                100L,
                "ui-det-" + UUID.randomUUID()
        ));

        mockMvc.perform(get("/transactions/new").with(user(testUser.getEmail()).roles("USER")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Transfer")))
                .andExpect(content().string(containsString("receiverEmail")));

        // User sees transaction detail (without admin Reverse button)
        mockMvc.perform(get("/transactions/" + tx.response().transactionId())
                        .with(user(testUser.getEmail()).roles("USER")))
                .andExpect(status().isOk())
                .andExpect(view().name("transaction-detail"))
                .andExpect(model().attributeExists("detail"))
                .andExpect(content().string(containsString("Double-Entry Movement")))
                .andExpect(content().string(not(containsString("Reverse Transaction"))));

        // Admin sees Reverse Transaction button
        mockMvc.perform(get("/transactions/" + tx.response().transactionId())
                        .with(user("admin@vaultcore.local").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Reverse Transaction")));

        mockMvc.perform(get("/transactions/" + UUID.randomUUID())
                        .with(user(testUser.getEmail()).roles("USER")))
                .andExpect(status().isNotFound())
                .andExpect(view().name("error/404"));
    }

    @Test
    void uiKitSemanticLandmarksAndXssEscapingHoldAcrossAllTemplates() throws Exception {
        // Ensure no template ever uses unescaped th:utext
        try (Stream<Path> paths = Files.walk(Path.of("src/main/resources/templates"))) {
            for (Path p : paths.filter(f -> f.toString().endsWith(".html")).toList()) {
                String tpl = Files.readString(p);
                org.assertj.core.api.Assertions.assertThat(tpl)
                        .as("Template %s must not contain th:utext", p)
                        .doesNotContain("th:utext");
            }
        }

        String xssPayload = "<script>alert(1)</script>";
        String xssEmail = "xss-" + UUID.randomUUID() + "@example.com";
        User xssUser = new User(null, xssPayload, xssEmail);
        xssUser.setRole(Role.USER);
        xssUser.setEnabled(true);
        xssUser = userRepository.save(xssUser);
        Asset gold = assetRepository.findByCode("GOLD_COINS").orElseThrow();
        accountRepository.save(new Account(null, xssUser, gold, AccountType.USER, 0L));
        var tx = transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.TOPUP, xssEmail, "GOLD_COINS", 25L, "xss-" + UUID.randomUUID()));

        for (String url : new String[]{
                "/",
                "/transactions/new",
                "/history",
                "/transactions/" + tx.response().transactionId(),
                "/account/password"
        }) {
            mockMvc.perform(get(url).with(user(xssEmail).roles("USER")))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Skip to main content")))
                    .andExpect(content().string(containsString("<main id=\"main-content\"")))
                    .andExpect(content().string(not(containsString(xssPayload))));
        }

        for (String adminUrl : new String[]{
                "/?viewAs=" + xssEmail,
                "/audit",
                "/admin",
                "/ui-kit"
        }) {
            mockMvc.perform(get(adminUrl).with(user("admin@vaultcore.local").roles("ADMIN")))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Skip to main content")))
                    .andExpect(content().string(containsString("<main id=\"main-content\"")))
                    .andExpect(content().string(not(containsString(xssPayload))));
        }

        // Static CSS/JS assets resolve directly with 200 OK
        for (String assetUrl : new String[]{
                "/css/palettes.css", "/css/tokens.css", "/css/base.css", "/css/components.css", "/css/pages.css",
                "/css/vaultcore.css", "/js/palette-init.js", "/js/auth.js", "/js/vaultcore.js"
        }) {
            mockMvc.perform(get(assetUrl)).andExpect(status().isOk());
        }
    }

    @Test
    void paletteConfigurationRendersDataPaletteAndFallsBackToAurora() throws Exception {
        try {
            for (String p : new String[]{"aurora", "mint", "sunrise", "ocean"}) {
                org.springframework.test.util.ReflectionTestUtils.setField(uiController, "configuredPalette", p);
                mockMvc.perform(get("/").with(user("aditisingh@gmail.com").roles("USER")))
                        .andExpect(status().isOk())
                        .andExpect(content().string(containsString("data-palette=\"" + p + "\"")))
                        .andExpect(content().string(containsString("<meta name=\"color-scheme\" content=\"light\">")));
            }

            org.springframework.test.util.ReflectionTestUtils.setField(uiController, "configuredPalette", "not-a-palette");
            mockMvc.perform(get("/").with(user("aditisingh@gmail.com").roles("USER")))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("data-palette=\"aurora\"")));

            // Admin /ui-kit accepts ?palette= preview while normal routes ignore it
            org.springframework.test.util.ReflectionTestUtils.setField(uiController, "configuredPalette", "aurora");
            mockMvc.perform(get("/").with(user("aditisingh@gmail.com").roles("USER")).param("palette", "mint"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("data-palette=\"aurora\"")));
            mockMvc.perform(get("/ui-kit").with(user("admin@vaultcore.local").roles("ADMIN")).param("palette", "mint"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("data-palette=\"mint\"")));
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(uiController, "configuredPalette", "aurora");
        }
    }
}
