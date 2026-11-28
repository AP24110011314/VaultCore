package com.vaultcore.wallet.controller;

import com.vaultcore.wallet.config.VaultCoreProperties;
import com.vaultcore.wallet.dto.request.CreateTransactionApiRequestDto;
import com.vaultcore.wallet.dto.request.ReversalRequestDto;
import com.vaultcore.wallet.dto.request.TransactionRequestDto;
import com.vaultcore.wallet.dto.request.TransferApiRequestDto;
import com.vaultcore.wallet.dto.request.TransferRequestDto;
import com.vaultcore.wallet.dto.response.AssetResponseDto;
import com.vaultcore.wallet.dto.response.AuditReconciliationResponseDto;
import com.vaultcore.wallet.dto.response.BalanceHistoryPointDto;
import com.vaultcore.wallet.dto.response.BalanceResponseDto;
import com.vaultcore.wallet.dto.response.ListTransactionResponseDto;
import com.vaultcore.wallet.dto.response.ReceiverLookupDto;
import com.vaultcore.wallet.dto.response.TransactionDetailResponseDto;
import com.vaultcore.wallet.dto.response.TransactionResponseDto;
import com.vaultcore.wallet.dto.response.UserAssetBalanceResponseDto;
import com.vaultcore.wallet.dto.response.UserResponseDto;
import com.vaultcore.wallet.enums.TransactionType;
import com.vaultcore.wallet.exception.ResourceNotFoundException;
import com.vaultcore.wallet.exception.TooManyRequestsException;
import com.vaultcore.wallet.security.AuthRateAndLockoutService;
import com.vaultcore.wallet.service.TransactionResult;
import com.vaultcore.wallet.service.TransactionService;
import jakarta.validation.Valid;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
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
    private final VaultCoreProperties properties;
    private final AuthRateAndLockoutService rateAndLockoutService;

    public TransactionController(TransactionService transactionService,
                                 VaultCoreProperties properties,
                                 AuthRateAndLockoutService rateAndLockoutService) {
        this.transactionService = transactionService;
        this.properties = properties;
        this.rateAndLockoutService = rateAndLockoutService;
    }

    @PostMapping("/transactions")
    public ResponseEntity<TransactionResponseDto> createTransaction(
            @Valid @RequestBody CreateTransactionApiRequestDto request,
            Authentication authentication) {
        String principalEmail = requirePrincipalEmail(authentication);
        boolean admin = isAdmin(authentication);

        String targetEmail;
        if (request.type() == TransactionType.BONUS) {
            if (!admin) {
                throw new AccessDeniedException("Bonus grants require an administrator");
            }
            targetEmail = resolveAdminOrSelfEmail(principalEmail, request.email());
        } else if (request.type() == TransactionType.TOPUP) {
            if (!admin && !properties.getSecurity().isSelfServiceTopup()) {
                throw new AccessDeniedException("Credits are added by an administrator");
            }
            targetEmail = admin
                    ? resolveAdminOrSelfEmail(principalEmail, request.email())
                    : enforceOwnEmail(principalEmail, request.email());
        } else if (request.type() == TransactionType.SPEND) {
            targetEmail = enforceOwnEmail(principalEmail, request.email());
        } else {
            throw new IllegalArgumentException(
                    "Use /api/v1/transfers for TRANSFER or /api/v1/transactions/{id}/reverse for REVERSAL");
        }

        TransactionRequestDto delegated = new TransactionRequestDto(
                request.type(),
                targetEmail,
                request.assetCode(),
                request.amount(),
                request.idempotencyKey()
        );
        TransactionResult result = transactionService.processTransaction(delegated);
        return ResponseEntity
                .status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(result.response());
    }

    @PostMapping("/transfers")
    public ResponseEntity<TransactionResponseDto> createTransfer(
            @Valid @RequestBody TransferApiRequestDto request,
            Authentication authentication) {
        String senderEmail = enforceOwnEmail(requirePrincipalEmail(authentication), request.senderEmail());
        TransferRequestDto delegated = new TransferRequestDto(
                senderEmail,
                request.receiverEmail(),
                request.assetCode(),
                request.amount(),
                request.idempotencyKey()
        );
        TransactionResult result = transactionService.processTransfer(delegated);
        return ResponseEntity
                .status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(result.response());
    }

    @PostMapping("/transactions/{id}/reverse")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<TransactionResponseDto> reverseTransaction(
            @PathVariable UUID id,
            @Valid @RequestBody ReversalRequestDto request) {
        TransactionResult result = transactionService.reverseTransaction(id, request);
        return ResponseEntity
                .status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(result.response());
    }

    @GetMapping("/transactions/{id}")
    public ResponseEntity<TransactionDetailResponseDto> getTransactionDetail(
            @PathVariable UUID id,
            Authentication authentication) {
        String principalEmail = requirePrincipalEmail(authentication);
        if (!isAdmin(authentication) && !transactionService.isUserPartyToTransaction(id, principalEmail)) {
            throw new ResourceNotFoundException("Transaction not found");
        }
        return ResponseEntity.ok(transactionService.getTransactionDetail(id));
    }

    @GetMapping({"/balance", "/wallet/balance"})
    public ResponseEntity<BalanceResponseDto> getBalance(
            @RequestParam(required = false) String email,
            @RequestParam String assetCode,
            Authentication authentication) {
        String targetEmail = resolveAuthorizedReadEmail(authentication, email);
        return ResponseEntity.ok(transactionService.getBalance(targetEmail, assetCode));
    }

    @GetMapping("/balances")
    public ResponseEntity<List<UserAssetBalanceResponseDto>> getBalances(
            @RequestParam(required = false) String email,
            Authentication authentication) {
        String targetEmail = resolveAuthorizedReadEmail(authentication, email);
        return ResponseEntity.ok(transactionService.getBalances(targetEmail));
    }

    @GetMapping("/balances/history")
    public ResponseEntity<List<BalanceHistoryPointDto>> getBalanceHistory(
            @RequestParam(required = false) String email,
            @RequestParam String assetCode,
            Authentication authentication) {
        String targetEmail = resolveAuthorizedReadEmail(authentication, email);
        return ResponseEntity.ok(transactionService.getBalanceHistory(targetEmail, assetCode));
    }

    @GetMapping("/assets")
    public ResponseEntity<List<AssetResponseDto>> getAssets() {
        return ResponseEntity.ok(transactionService.getAllAssets());
    }

    @GetMapping("/users")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<UserResponseDto>> getUsers() {
        return ResponseEntity.ok(transactionService.getAllUsers());
    }

    @GetMapping("/users/lookup")
    public ResponseEntity<ReceiverLookupDto> lookupReceiver(
            @RequestParam String email,
            Authentication authentication) {
        String principalEmail = requirePrincipalEmail(authentication);
        if (!rateAndLockoutService.tryConsumeLookupQuota(principalEmail)) {
            throw new TooManyRequestsException("Too many recipient lookup requests; please wait a moment");
        }
        String displayName = transactionService.lookupEnabledReceiverDisplayName(email);
        return ResponseEntity.ok(new ReceiverLookupDto(displayName));
    }

    @GetMapping("/transactions")
    public ResponseEntity<List<ListTransactionResponseDto>> getTransactions(
            @RequestParam(required = false) String email,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) String assetCode,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            Authentication authentication) {

        String targetEmail = resolveAuthorizedReadEmail(authentication, email);

        Instant fromInstant = transactionService.parseFromDate(from);
        Instant toInstant = transactionService.parseToDate(to);
        if (fromInstant != null && toInstant != null && fromInstant.isAfter(toInstant)) {
            throw new IllegalArgumentException("'from' date must not be after 'to' date");
        }

        long total = transactionService.countTransactions(targetEmail, type, assetCode, fromInstant, toInstant);
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-Total-Count", String.valueOf(total));

        boolean paginated = (page != null || size != null);
        if (paginated) {
            int pageNum = (page != null) ? Math.max(0, page) : 0;
            int pageSize = (size != null) ? Math.min(100, Math.max(1, size)) : 50;
            List<ListTransactionResponseDto> results = transactionService.getTransactionHistory(
                    targetEmail, type, assetCode, fromInstant, toInstant, pageNum, pageSize, true);
            headers.add("X-Page-Number", String.valueOf(pageNum));
            headers.add("X-Page-Size", String.valueOf(pageSize));
            return ResponseEntity.ok().headers(headers).body(results);
        }

        List<ListTransactionResponseDto> results = transactionService.getTransactionHistory(
                targetEmail, type, assetCode, fromInstant, toInstant, 0, 50, false);
        return ResponseEntity.ok().headers(headers).body(results);
    }

    @GetMapping(value = "/transactions/export", produces = "text/csv")
    public ResponseEntity<StreamingResponseBody> exportTransactionsCsv(
            @RequestParam(required = false) String email,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) String assetCode,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            Authentication authentication) {

        String targetEmail = resolveAuthorizedReadEmail(authentication, email);

        Instant fromInstant = transactionService.parseFromDate(from);
        Instant toInstant = transactionService.parseToDate(to);
        if (fromInstant != null && toInstant != null && fromInstant.isAfter(toInstant)) {
            throw new IllegalArgumentException("'from' date must not be after 'to' date");
        }

        StreamingResponseBody stream = outputStream -> {
            var writer = new OutputStreamWriter(outputStream, StandardCharsets.UTF_8);
            transactionService.writeTransactionsCsv(targetEmail, type, assetCode, fromInstant, toInstant, writer);
        };

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename("vaultcore-transactions.csv", StandardCharsets.UTF_8)
                .build());

        return ResponseEntity.ok().headers(headers).body(stream);
    }

    @GetMapping("/audit/reconciliation")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<AuditReconciliationResponseDto> getAuditReconciliation() {
        return ResponseEntity.ok(transactionService.getReconciliationAudit());
    }

    private String resolveAuthorizedReadEmail(Authentication authentication, String requestedEmail) {
        String principalEmail = requirePrincipalEmail(authentication);
        if (isAdmin(authentication)) {
            return resolveAdminOrSelfEmail(principalEmail, requestedEmail);
        }
        return enforceOwnEmail(principalEmail, requestedEmail);
    }

    private String resolveAdminOrSelfEmail(String principalEmail, String requestedEmail) {
        if (requestedEmail != null && !requestedEmail.isBlank()) {
            return requestedEmail.trim().toLowerCase(Locale.ROOT);
        }
        return principalEmail;
    }

    private String enforceOwnEmail(String principalEmail, String requestedEmail) {
        if (requestedEmail != null && !requestedEmail.isBlank()
                && !requestedEmail.trim().equalsIgnoreCase(principalEmail)) {
            throw new AccessDeniedException("You are not authorized to act on another user's wallet");
        }
        return principalEmail;
    }

    private String requirePrincipalEmail(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated() || authentication.getName() == null) {
            throw new AccessDeniedException("Authentication is required");
        }
        return authentication.getName().trim().toLowerCase(Locale.ROOT);
    }

    private boolean isAdmin(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }
}
