package com.vaultcore.wallet.service;

import com.vaultcore.wallet.dto.request.CreateAccountRequestDto;
import com.vaultcore.wallet.dto.request.CreateAssetRequestDto;
import com.vaultcore.wallet.dto.request.CreateUserRequestDto;
import com.vaultcore.wallet.dto.response.AdminAccountResponseDto;
import com.vaultcore.wallet.dto.response.AssetResponseDto;
import com.vaultcore.wallet.dto.response.UserResponseDto;
import com.vaultcore.wallet.enums.AccountType;
import com.vaultcore.wallet.enums.Role;
import com.vaultcore.wallet.exception.ResourceNotFoundException;
import com.vaultcore.wallet.model.Account;
import com.vaultcore.wallet.model.Asset;
import com.vaultcore.wallet.model.User;
import com.vaultcore.wallet.repository.AccountRepository;
import com.vaultcore.wallet.repository.AssetRepository;
import com.vaultcore.wallet.repository.UserRepository;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminService {

    public record AdminResult<T>(T body, boolean created) {
    }

    private final UserRepository userRepository;
    private final AssetRepository assetRepository;
    private final AccountRepository accountRepository;

    public AdminService(UserRepository userRepository,
                        AssetRepository assetRepository,
                        AccountRepository accountRepository) {
        this.userRepository = userRepository;
        this.assetRepository = assetRepository;
        this.accountRepository = accountRepository;
    }

    @Transactional
    public AdminResult<UserResponseDto> createUser(CreateUserRequestDto request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        Optional<User> existing = userRepository.findByEmailIgnoreCase(normalizedEmail);
        if (existing.isPresent()) {
            return new AdminResult<>(toUserDto(existing.get()), false);
        }

        try {
            User created = new User(null, request.name().trim(), normalizedEmail);
            created.setRole(Role.USER);
            created.setEnabled(true);
            User saved = userRepository.saveAndFlush(created);
            return new AdminResult<>(toUserDto(saved), true);
        } catch (DataIntegrityViolationException ex) {
            User u = userRepository.findByEmailIgnoreCase(normalizedEmail).orElseThrow(() -> ex);
            return new AdminResult<>(toUserDto(u), false);
        }
    }

    private UserResponseDto toUserDto(User u) {
        return new UserResponseDto(
                u.getId(),
                u.getName(),
                u.getEmail(),
                u.getRole() != null ? u.getRole().name() : "USER",
                u.isEnabled(),
                u.getPasswordHash() != null && !u.getPasswordHash().isBlank(),
                u.isLockedAt(Instant.now())
        );
    }

    @Transactional
    public AdminResult<AssetResponseDto> createAsset(CreateAssetRequestDto request) {
        String normalizedCode = request.code().trim().toUpperCase(Locale.ROOT);
        Optional<Asset> existing = assetRepository.findByCode(normalizedCode);
        if (existing.isPresent()) {
            Asset asset = existing.get();
            ensureSystemAccount(asset);
            return new AdminResult<>(new AssetResponseDto(asset.getCode(), asset.getName()), false);
        }

        try {
            Asset saved = assetRepository.saveAndFlush(new Asset(null, request.name().trim(), normalizedCode));
            ensureSystemAccount(saved);
            return new AdminResult<>(new AssetResponseDto(saved.getCode(), saved.getName()), true);
        } catch (DataIntegrityViolationException ex) {
            Asset asset = assetRepository.findByCode(normalizedCode).orElseThrow(() -> ex);
            ensureSystemAccount(asset);
            return new AdminResult<>(new AssetResponseDto(asset.getCode(), asset.getName()), false);
        }
    }

    @Transactional
    public AdminResult<AdminAccountResponseDto> createAccount(CreateAccountRequestDto request) {
        User user = userRepository.findByEmailIgnoreCase(request.email().trim())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        Asset asset = assetRepository.findByCode(request.assetCode().trim().toUpperCase(Locale.ROOT))
                .orElseThrow(() -> new ResourceNotFoundException("Asset not found"));

        Optional<Account> existing = accountRepository.findByUserIdAndAssetId(user.getId(), asset.getId());
        if (existing.isPresent()) {
            return new AdminResult<>(toAccountDto(existing.get(), user, asset), false);
        }

        try {
            Account saved = accountRepository.saveAndFlush(new Account(null, user, asset, AccountType.USER, 0L));
            return new AdminResult<>(toAccountDto(saved, user, asset), true);
        } catch (DataIntegrityViolationException ex) {
            Account acc = accountRepository.findByUserIdAndAssetId(user.getId(), asset.getId())
                    .orElseThrow(() -> ex);
            return new AdminResult<>(toAccountDto(acc, user, asset), false);
        }
    }

    private void ensureSystemAccount(Asset asset) {
        if (accountRepository.findByTypeAndAssetId(AccountType.SYSTEM, asset.getId()).isEmpty()) {
            accountRepository.saveAndFlush(new Account(null, null, asset, AccountType.SYSTEM, 0L));
        }
    }

    private AdminAccountResponseDto toAccountDto(Account account, User user, Asset asset) {
        return new AdminAccountResponseDto(
                account.getId(),
                user.getId(),
                user.getEmail(),
                asset.getCode(),
                asset.getName(),
                account.getBalance()
        );
    }
}
