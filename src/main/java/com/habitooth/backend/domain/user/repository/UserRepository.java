package com.habitooth.backend.domain.user.repository;

import com.habitooth.backend.domain.user.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    // 이메일 중복 가입 확인 메서드
    boolean existsByEmail(String email);
    Optional<User> findByEmail(String email);
    boolean existsByIdAndToothProfileSetAtIsNotNull(Long id);
}