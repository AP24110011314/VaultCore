package com.vaultcore.wallet.controller;

import com.vaultcore.wallet.dto.request.AdminSetEnabledRequestDto;
import com.vaultcore.wallet.dto.request.AdminSetPasswordRequestDto;
import com.vaultcore.wallet.dto.request.CreateAccountRequestDto;
import com.vaultcore.wallet.dto.request.CreateAssetRequestDto;
import com.vaultcore.wallet.dto.request.CreateUserRequestDto;
import com.vaultcore.wallet.dto.response.AdminAccountResponseDto;
import com.vaultcore.wallet.dto.response.AssetResponseDto;
import com.vaultcore.wallet.dto.response.UserResponseDto;
import com.vaultcore.wallet.service.AdminService;
import com.vaultcore.wallet.service.AdminService.AdminResult;
import com.vaultcore.wallet.service.UserAuthService;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private final AdminService adminService;
    private final UserAuthService userAuthService;

    public AdminController(AdminService adminService, UserAuthService userAuthService) {
        this.adminService = adminService;
        this.userAuthService = userAuthService;
    }

    @PostMapping("/users")
    public ResponseEntity<UserResponseDto> createUser(@Valid @RequestBody CreateUserRequestDto request) {
        AdminResult<UserResponseDto> result = adminService.createUser(request);
        return ResponseEntity
                .status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(result.body());
    }

    @PostMapping("/users/{id}/password")
    public ResponseEntity<UserResponseDto> setUserPassword(
            @PathVariable UUID id,
            @Valid @RequestBody AdminSetPasswordRequestDto request) {
        return ResponseEntity.ok(userAuthService.adminSetPassword(id, request.password()));
    }

    @PostMapping("/users/{id}/enabled")
    public ResponseEntity<UserResponseDto> setUserEnabled(
            @PathVariable UUID id,
            @Valid @RequestBody AdminSetEnabledRequestDto request,
            Authentication authentication) {
        String actingEmail = authentication != null ? authentication.getName() : null;
        return ResponseEntity.ok(userAuthService.adminSetEnabled(id, request.enabled(), actingEmail));
    }

    @PostMapping("/assets")
    public ResponseEntity<AssetResponseDto> createAsset(@Valid @RequestBody CreateAssetRequestDto request) {
        AdminResult<AssetResponseDto> result = adminService.createAsset(request);
        return ResponseEntity
                .status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(result.body());
    }

    @PostMapping("/accounts")
    public ResponseEntity<AdminAccountResponseDto> createAccount(@Valid @RequestBody CreateAccountRequestDto request) {
        AdminResult<AdminAccountResponseDto> result = adminService.createAccount(request);
        return ResponseEntity
                .status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(result.body());
    }
}
