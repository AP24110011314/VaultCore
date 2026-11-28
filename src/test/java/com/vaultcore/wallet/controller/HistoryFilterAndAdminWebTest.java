package com.vaultcore.wallet.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vaultcore.wallet.dto.request.CreateAccountRequestDto;
import com.vaultcore.wallet.dto.request.CreateAssetRequestDto;
import com.vaultcore.wallet.dto.request.CreateUserRequestDto;
import com.vaultcore.wallet.dto.request.TransactionRequestDto;
import com.vaultcore.wallet.dto.request.TransferRequestDto;
import com.vaultcore.wallet.enums.AccountType;
import com.vaultcore.wallet.enums.TransactionType;
import com.vaultcore.wallet.model.Asset;
import com.vaultcore.wallet.model.User;
import com.vaultcore.wallet.support.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class HistoryFilterAndAdminWebTest extends AbstractIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    void adminEndpointsCreateIdempotentlyAndEnforceSingleSystemAccountInvariant() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String email = "admin-new-" + suffix + "@example.com";
        String assetCode = "SILVER_" + suffix.toUpperCase();

        // 1. Create user -> 201, repeat -> 200
        CreateUserRequestDto userReq = new CreateUserRequestDto("=FormulaName", email);
        mockMvc.perform(post("/api/v1/admin/users")
                        .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(userReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email", is(email)));

        mockMvc.perform(post("/api/v1/admin/users")
                        .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(userReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email", is(email)));

        // 2. Create asset -> 201 (and creates exactly 1 SYSTEM account), repeat -> 200
        CreateAssetRequestDto assetReq = new CreateAssetRequestDto("Silver Stars", assetCode);
        mockMvc.perform(post("/api/v1/admin/assets")
                        .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(assetReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code", is(assetCode)));

        mockMvc.perform(post("/api/v1/admin/assets")
                        .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(assetReq)))
                .andExpect(status().isOk());

        Asset asset = assetRepository.findByCode(assetCode).orElseThrow();
        long systemAccountCount = accountRepository.findAll().stream()
                .filter(a -> a.getAsset().getId().equals(asset.getId()) && a.getType() == AccountType.SYSTEM)
                .count();
        assertThat(systemAccountCount).isEqualTo(1L);

        // 3. Open account -> 201, repeat -> 200
        CreateAccountRequestDto accReq = new CreateAccountRequestDto(email, assetCode);
        mockMvc.perform(post("/api/v1/admin/accounts")
                        .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(accReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assetCode", is(assetCode)))
                .andExpect(jsonPath("$.balance", is(0)));

        mockMvc.perform(post("/api/v1/admin/accounts")
                        .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(accReq)))
                .andExpect(status().isOk());

        // Topup works immediately on newly provisioned user/asset/account without seed data
        transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.TOPUP, email, assetCode, 250L, "adm-top-" + suffix));
        assertThat(transactionService.getBalance(email, assetCode).balance()).isEqualTo(250L);
        assertAllLedgerInvariants();
    }

    @Test
    void historyFiltersAndCsvExportProtectAgainstFormulaInjection() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String email = "csv-" + suffix + "@example.com";
        String dangerEmail = "=cmd@example.com";

        userRepository.save(new User(null, "CSV User", email));
        userRepository.save(new User(null, "Formula User", dangerEmail));
        mockMvc.perform(post("/api/v1/admin/accounts")
                        .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateAccountRequestDto(email, "GOLD_COINS"))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/admin/accounts")
                        .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateAccountRequestDto(email, "DIAMONDS"))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/admin/accounts")
                        .with(httpBasic("admin@vaultcore.local", "VaultCoreAdmin!2026"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateAccountRequestDto(dangerEmail, "GOLD_COINS"))))
                .andExpect(status().isCreated());

        transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.TOPUP, email, "GOLD_COINS", 100L, "f1-" + suffix));
        transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.BONUS, email, "DIAMONDS", 40L, "f2-" + suffix));
        transactionService.processTransfer(new TransferRequestDto(
                email, dangerEmail, "GOLD_COINS", 25L, "f3-" + suffix));

        // Filter by type=BONUS + X-Total-Count always present
        mockMvc.perform(get("/api/v1/transactions")
                        .with(user(email).roles("USER"))
                        .param("type", "BONUS"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "1"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].assetCode", is("DIAMONDS")));

        // Filter by assetCode=GOLD_COINS
        mockMvc.perform(get("/api/v1/transactions")
                        .with(user(email).roles("USER"))
                        .param("assetCode", "GOLD_COINS"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "2"))
                .andExpect(jsonPath("$", hasSize(2)));

        // Export CSV with formula injection protection
        var asyncResult = mockMvc.perform(get("/api/v1/transactions/export")
                        .with(user(email).roles("USER")))
                .andExpect(request().asyncStarted())
                .andReturn();

        String csv = mockMvc.perform(asyncDispatch(asyncResult))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", containsString("text/csv")))
                .andExpect(header().string("Content-Disposition", containsString("vaultcore-transactions.csv")))
                .andReturn().getResponse().getContentAsString();

        assertThat(csv).contains("Transaction ID,Type,Asset,Amount,Direction,Counterparty,Status,Original Transaction ID,Created At");
        assertThat(csv).contains("'=cmd@example.com");
        assertThat(csv).doesNotContain(",=cmd@example.com");
    }

    @Test
    void adminAndFilteredHistoryUiPagesRender() throws Exception {
        mockMvc.perform(get("/admin")
                        .with(user("admin@vaultcore.local").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(containsString("Admin Setup")));

        mockMvc.perform(get("/history")
                        .with(user("aditisingh@gmail.com").roles("USER"))
                        .param("type", "TOPUP"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(containsString("Export CSV")));
    }
}
