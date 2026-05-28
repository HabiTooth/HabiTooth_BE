package com.habitooth.backend.domain.user.service;

import com.habitooth.backend.domain.user.config.JwtTokenProvider;
import com.habitooth.backend.domain.user.converter.AuthConverter;
import com.habitooth.backend.domain.user.dto.request.LoginRequest;
import com.habitooth.backend.domain.user.dto.request.SignUpRequest;
import com.habitooth.backend.domain.user.dto.response.LoginResponse;
import com.habitooth.backend.domain.user.entity.User;
import com.habitooth.backend.domain.user.repository.UserRepository;
import com.habitooth.backend.global.error.AuthHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.habitooth.backend.global.error.CustomException;
import com.habitooth.backend.global.error.ErrorCode;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final BCryptPasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;

    @Transactional
    public void signUp(SignUpRequest request) {
        // 이메일 중복 체크
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new AuthHandler(ErrorCode.DUPLICATED_EMAIL);
        }

        // 패스워드 암호화
        String encodedPassword = passwordEncoder.encode(request.getPassword());

        // User 객체 생성
        User newUser = AuthConverter.toUser(request, encodedPassword);

        //  DB에 저장
        userRepository.save(newUser);
    }

    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        // 이메일로 유저 찾기 (없으면 예외 발생)
        User user = userRepository.findByEmail(request.getEmail())
                .orElseThrow(() -> new AuthHandler(ErrorCode.USER_NOT_FOUND));

        // 비밀번호 일치 여부 확인
        if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new AuthHandler(ErrorCode.INVALID_PASSWORD);
        }

        // 검증 성공 시 JWT 토큰 발급
        String accessToken = jwtTokenProvider.createToken(user.getEmail());

        return AuthConverter.toLoginResponse(accessToken);
    }
}