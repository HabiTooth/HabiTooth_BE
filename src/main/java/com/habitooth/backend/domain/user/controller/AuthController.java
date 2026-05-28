package com.habitooth.backend.domain.user.controller;

import com.habitooth.backend.domain.user.dto.request.SocialLoginRequest;
import com.habitooth.backend.domain.user.dto.request.LoginRequest;
import com.habitooth.backend.domain.user.dto.request.SignUpRequest;
import com.habitooth.backend.domain.user.dto.response.LoginResponse;
import com.habitooth.backend.domain.user.service.AuthService;
import com.habitooth.backend.global.common.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth") // 공통 경로
@RequiredArgsConstructor
@Tag(name = "Auth API", description = "회원가입 및 로그인 관련 API")
public class AuthController {

    private final AuthService authService;

    @PostMapping("/signup") // 상세 경로 및 Method
    @Operation(summary = "이메일 회원가입 API", description = "이메일/비밀번호/이름/생년월일로 회원가입합니다.")
    public ApiResponse<String> signUp(@RequestBody SignUpRequest request) {
        authService.signUp(request);
        return ApiResponse.onSuccess("회원가입이 완료되었습니다.");
    }

    @PostMapping("/login")
    @Operation(summary = "이메일 로그인 API", description = "이메일/비밀번호로 로그인 후 JWT Access Token을 발급합니다.")
    public ApiResponse<LoginResponse> login(@RequestBody LoginRequest request) {
        LoginResponse response = authService.login(request);
        return ApiResponse.onSuccess(response);
    }

    @PostMapping("/social")
    @Operation(summary = "SNS 로그인 API", description = "카카오/구글 OAuth 인가 코드로 로그인 후 JWT Access Token을 발급합니다.")
    public ApiResponse<LoginResponse> socialLogin(@RequestBody SocialLoginRequest request) {
        LoginResponse response = authService.socialLogin(request);
        return ApiResponse.onSuccess(response);
    }
}