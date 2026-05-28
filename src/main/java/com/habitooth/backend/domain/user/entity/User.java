package com.habitooth.backend.domain.user.entity;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor
@Table(name = "users")
@EntityListeners(AuditingEntityListener.class) // created_at 자동 생성을 위한 리스너
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "user_id") // ERD 반영: DB 컬럼명 지정
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(name = "password_hash") // 소셜 로그인 사용자는 비밀번호 X
    private String password;

    @Column(nullable = false)
    private String name;

    @Column(name = "birth_date")
    private LocalDate birthDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SocialProvider provider;

    @CreatedDate
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Builder
    public User(String email, String password, String name, LocalDate birthDate, SocialProvider provider) {
        this.email = email;
        this.password = password;
        this.name = name;
        this.birthDate = birthDate;
        this.provider = provider;
    }
}