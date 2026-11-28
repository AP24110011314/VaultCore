package com.vaultcore.wallet.controller;

import com.vaultcore.wallet.dto.request.ReversalRequestDto;
import com.vaultcore.wallet.dto.request.TransactionRequestDto;
import com.vaultcore.wallet.dto.request.TransferRequestDto;
import com.vaultcore.wallet.dto.response.AssetResponseDto;
import com.vaultcore.wallet.dto.response.AuditReconciliationResponseDto;
import com.vaultcore.wallet.dto.response.BalanceHistoryPointDto;
import com.vaultcore.wallet.dto.response.BalanceResponseDto;
import com.vaultcore.wallet.dto.response.ListTransactionResponseDto;
import com.vaultcore.wallet.dto.response.TransactionDetailResponseDto;
import com.vaultcore.wallet.dto.response.TransactionResponseDto;
import com.vaultcore.wallet.dto.response.UserAssetBalanceResponseDto;
import com.vaultcore.wallet.dto.response.UserResponseDto;
import com.vaultcore.wallet.enums.TransactionType;
import com.vaultcore.wallet.service.TransactionResult;
import com.vaultcore.wallet.service.TransactionService;
import jakarta.validation.Valid;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@RequestMapping("/api/v1")
public class TransactionController {

    private final TransactionService transactionService;

    public TransactionController(TransactionService transactionService) {
        this.transactionService = transactionService;
    }

    @PostMapping("/transactions")
    public ResponseEntity<TransactionResponseDto> createTransaction(@Valid @RequestBody TransactionRequestDto request) {
        TransactionResult result = transactionService.processTransaction(request);
        return ResponseEntity
                .status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(result.response());
    }

    @PostMapping("/transfers")
    public ResponseEntity<TransactionResponseDto> createTransfer(@Valid @RequestBody TransferRequestDto request) {
        TransactionResult result = transactionService.processTransfer(request);
        return ResponseEntity
                .status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(result.response());
    }

    @PostMapping("/transactions/{id}/reverse")
    public ResponseEntity<TransactionResponseDto> reverseTransaction(
            @PathVariable UUID id,
            @Valid @RequestBody ReversalRequestDto request) {
        TransactionResult result = transactionService.reverseTransaction(id, request);
        return ResponseEntity
                .status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(result.response());
    }

    @GetMapping("/transactions/{id}")
    public ResponseEntity<TransactionDetailResponseDto> getTransactionDetail(@PathVariable UUID id) {
        return ResponseEntity.ok(transactionService.getTransactionDetail(id));
    }

    @GetMapping({"/balance", "/wallet/balance"})
    public ResponseEntity<BalanceResponseDto> getBalance(@RequestParam String email, @RequestParam String assetCode) {
        return ResponseEntity.ok(transactionService.getBalance(email, assetCode));
    }

    @GetMapping("/balances")
    public ResponseEntity<List<UserAssetBalanceResponseDto>> getBalances(@RequestParam String email) {
        return ResponseEntity.ok(transactionService.getBalances(email));
    }

    @GetMapping("/balances/history")
    public ResponseEntity<List<BalanceHistoryPointDto>> getBalanceHistory(
            @RequestParam String email,
            @RequestParam String assetCode) {
        return ResponseEntity.ok(transactionService.getBalanceHistory(email, assetCode));
    }

    @GetMapping("/assets")
    public ResponseEntity<List<AssetResponseDto>> getAssets() {
        return ResponseEntity.ok(transactionService.getAllAssets());
    }

    @GetMapping("/users")
    public ResponseEntity<List<UserResponseDto>> getUsers() {
        return ResponseEntity.ok(transactionService.getAllUsers());
    }

    @GetMapping("/transactions")
    public ResponseEntity<List<ListTransactionResponseDto>> getTransactions(
            @RequestParam String email,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) String assetCode,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        Instant fromInstant = transactionService.parseFromDate(from);
        Instant toInstant = transactionService.parseToDate(to);
        if (fromInstant != null && toInstant != null && fromInstant.isAfter(toInstant)) {
            throw new IllegalArgumentException("'from' date must not be after 'to' date");
        }

        long total = transactionService.countTransactions(email, type, assetCode, fromInstant, toInstant);
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-Total-Count", String.valueOf(total));

        boolean paginated = (page != null || size != null);
        if (paginated) {
            int pageNum = (page != null) ? Math.max(0, page) : 0;
            int pageSize = (size != null) ? Math.min(100, Math.max(1, size)) : 50;
            List<ListTransactionResponseDto> results = transactionService.getTransactionHistory(
                    email, type, assetCode, fromInstant, toInstant, pageNum, pageSize, true);
            headers.add("X-Page-Number", String.valueOf(pageNum));
            headers.add("X-Page-Size", String.valueOf(pageSize));
            return ResponseEntity.ok().headers(headers).body(results);
        }

        List<ListTransactionResponseDto> results = transactionService.getTransactionHistory(
                email, type, assetCode, fromInstant, toInstant, 0, 50, false);
        return ResponseEntity.ok().headers(headers).body(results);
    }

    @GetMapping(value = "/transactions/export", produces = "text/csv")
    public ResponseEntity<StreamingResponseBody> exportTransactionsCsv(
            @RequestParam String email,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) String assetCode,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to) {

        Instant fromInstant = transactionService.parseFromDate(from);
        Instant toInstant = transactionService.parseToDate(to);
        if (fromInstant != null && toInstant != null && fromInstant.isAfter(toInstant)) {
            throw new IllegalArgumentException("'from' date must not be after 'to' date");
        }

        StreamingResponseBody stream = outputStream -> {
            var writer = new OutputStreamWriter(outputStream, StandardCharsets.UTF_8);
            transactionService.writeTransactionsCsv(email, type, assetCode, fromInstant, toInstant, writer);
        };

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename("vaultcore-transactions.csv", StandardCharsets.UTF_8)
                .build());

        return ResponseEntity.ok().headers(headers).body(stream);
    }

    @GetMapping("/audit/reconciliation")
    public ResponseEntity<AuditReconciliationResponseDto> getAuditReconciliation() {
        return ResponseEntity.ok(transactionService.getReconciliationAudit());
    }
}
