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
@EntityListeners(AuditingEntityListener.class)
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "user_id")
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(name = "password_hash")
    private String password;

    @Column(nullable = false)
    private String name;

    @Column(name = "birth_date")
    private LocalDate birthDate;

    @Column(name = "last_dental_visit_at")
    private LocalDate lastDentalVisitAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SocialProvider provider;

    @Column(name = "push_notification_enabled", nullable = false)
    private boolean pushNotificationEnabled = true;

    @Column(name = "report_notification_enabled", nullable = false)
    private boolean reportNotificationEnabled = true;

    @Column(name = "tooth_profile_set_at")
    private LocalDateTime toothProfileSetAt;

    /**
     * 전시회 시연용 계정 여부. true 면 AI 분석 요청에 demo_mode=true 를 실어 구강 모형 데이터용 파이프라인을 탄다.
     * 회원가입 시 항상 false 이고, 시연 계정은 운영자가 DB 에서 직접 켠다(API 로는 바꿀 수 없다).
     */
    @Column(name = "demo_mode", nullable = false)
    private boolean demoMode = false;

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
        this.pushNotificationEnabled = true;
        this.reportNotificationEnabled = true;
        this.demoMode = false;
    }

    public void updateProfile(String name, LocalDate birthDate, LocalDate lastDentalVisitAt) {
        this.name = name;
        this.birthDate = birthDate;
        this.lastDentalVisitAt = lastDentalVisitAt;
    }

    public void updateNotification(boolean pushNotificationEnabled, boolean reportNotificationEnabled) {
        this.pushNotificationEnabled = pushNotificationEnabled;
        this.reportNotificationEnabled = reportNotificationEnabled;
    }

    public void markToothProfileSet(LocalDateTime at) {
        this.toothProfileSetAt = at;
    }

    public boolean isToothProfileSet() {
        return toothProfileSetAt != null;
    }
}