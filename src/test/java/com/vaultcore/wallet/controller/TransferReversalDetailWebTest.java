package com.vaultcore.wallet.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.vaultcore.wallet.dto.request.ReversalRequestDto;
import com.vaultcore.wallet.dto.request.TransactionRequestDto;
import com.vaultcore.wallet.dto.request.TransferRequestDto;
import com.vaultcore.wallet.enums.AccountType;
import com.vaultcore.wallet.enums.TransactionType;
import com.vaultcore.wallet.exception.GlobalExceptionHandler;
import com.vaultcore.wallet.model.Account;
import com.vaultcore.wallet.model.Asset;
import com.vaultcore.wallet.model.User;
import com.vaultcore.wallet.service.TransactionResult;
import com.vaultcore.wallet.support.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TransferReversalDetailWebTest extends AbstractIntegrationTest {

    @Autowired
    private TransactionController transactionController;

    @Autowired
    private GlobalExceptionHandler globalExceptionHandler;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(transactionController)
                .setControllerAdvice(globalExceptionHandler)
                .build();
    }

    private User createTestUser(long initialGold) {
        String email = "web-tr-" + UUID.randomUUID() + "@example.com";
        User user = userRepository.save(new User(null, "Web TR User", email));
        Asset gold = assetRepository.findByCode("GOLD_COINS").orElseThrow();
        accountRepository.save(new Account(null, user, gold, AccountType.USER, 0L));
        if (initialGold > 0) {
            transactionService.processTransaction(new TransactionRequestDto(
                    TransactionType.TOPUP, email, "GOLD_COINS", initialGold, "init-" + UUID.randomUUID()));
        }
        return user;
    }

    @Test
    void transferDetailAndReversalEndpointsWorkEndToEnd() throws Exception {
        User alice = createTestUser(300L);
        User bob = createTestUser(50L);

        String txfKey = "web-txf-" + UUID.randomUUID();
        TransferRequestDto transferDto = new TransferRequestDto(
                alice.getEmail(), bob.getEmail(), "GOLD_COINS", 120L, txfKey);

        mockMvc.perform(post("/api/v1/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(transferDto)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transactionType", is("TRANSFER")))
                .andExpect(jsonPath("$.amount", is(120)))
                .andExpect(jsonPath("$.balanceAfter", is(180)));

        // Replay returns 200 OK
        String body = mockMvc.perform(post("/api/v1/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(transferDto)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceAfter", is(180)))
                .andReturn().getResponse().getContentAsString();

        String txId = objectMapper.readTree(body).get("transactionId").asText();

        // Detail endpoint returns 2 ledger entries
        mockMvc.perform(get("/api/v1/transactions/" + txId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId", is(txId)))
                .andExpect(jsonPath("$.transactionType", is("TRANSFER")))
                .andExpect(jsonPath("$.entries", hasSize(2)));

        // Reverse endpoint -> 201, then double reverse -> 409 Conflict
        ReversalRequestDto revReq = new ReversalRequestDto("web-rev-" + UUID.randomUUID(), "Mistake");
        mockMvc.perform(post("/api/v1/transactions/" + txId + "/reverse")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(revReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transactionType", is("REVERSAL")));

        ReversalRequestDto dupRevReq = new ReversalRequestDto("web-rev-dup-" + UUID.randomUUID(), "Again");
        mockMvc.perform(post("/api/v1/transactions/" + txId + "/reverse")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dupRevReq)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("Conflict")))
                .andExpect(jsonPath("$.message", is("Transaction has already been reversed")));

        // Unknown transaction detail -> 404
        mockMvc.perform(get("/api/v1/transactions/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error", is("Not Found")))
                .andExpect(jsonPath("$.message", is("Transaction not found")));
    }

    @Test
    void insufficientBalanceToReverseReturns409() throws Exception {
        User alice = createTestUser(100L);
        TransactionResult topup = transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.TOPUP, alice.getEmail(), "GOLD_COINS", 50L, "tp-" + UUID.randomUUID()));
        transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.SPEND, alice.getEmail(), "GOLD_COINS", 120L, "sp-" + UUID.randomUUID()));

        mockMvc.perform(post("/api/v1/transactions/" + topup.response().transactionId() + "/reverse")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReversalRequestDto("rk-" + UUID.randomUUID(), null))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("Conflict")))
                .andExpect(jsonPath("$.message", is("Insufficient balance to reverse transaction")));
    }
}
