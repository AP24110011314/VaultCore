package com.vaultcore.wallet.controller;

import com.vaultcore.wallet.dto.request.CreateAccountRequestDto;
import com.vaultcore.wallet.dto.request.CreateAssetRequestDto;
import com.vaultcore.wallet.dto.request.CreateUserRequestDto;
import com.vaultcore.wallet.dto.response.AdminAccountResponseDto;
import com.vaultcore.wallet.dto.response.AssetResponseDto;
import com.vaultcore.wallet.dto.response.UserResponseDto;
import com.vaultcore.wallet.service.AdminService;
import com.vaultcore.wallet.service.AdminService.AdminResult;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final AdminService adminService;

    public AdminController(AdminService adminService) {
        this.adminService = adminService;
    }

    @PostMapping("/users")
    public ResponseEntity<UserResponseDto> createUser(@Valid @RequestBody CreateUserRequestDto request) {
        AdminResult<UserResponseDto> result = adminService.createUser(request);
        return ResponseEntity
                .status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(result.body());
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
