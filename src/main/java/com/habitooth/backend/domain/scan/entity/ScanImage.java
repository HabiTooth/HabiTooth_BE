package com.habitooth.backend.domain.scan.entity;

import com.habitooth.backend.global.common.BaseEntity;
import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;

@Getter
@Entity
@Table(name = "scan_image")
@EntityListeners(AuditingEntityListener.class)
@NoArgsConstructor
public class ScanImage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "image_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "session_id", nullable = false)
    private ScanSession scanSession;

    @Enumerated(EnumType.STRING)
    @Column(name = "image_type", nullable = false)
    private ScanImageType imageType;

    @Enumerated(EnumType.STRING)
    @Column(name = "region", nullable = false)
    private ScanRegion region;

    @Column(name = "s3_url", nullable = false, length = 1000)
    private String imageUrl;

    @CreatedDate
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "captured_at", nullable = false)
    private LocalDateTime capturedAt;

    @Builder
    private ScanImage(
            ScanSession scanSession,
            ScanImageType imageType,
            ScanRegion region,
            String imageUrl,
            LocalDateTime capturedAt
    ) {
        this.scanSession = scanSession;
        this.imageType = imageType;
        this.region = region;
        this.imageUrl = imageUrl;
        this.capturedAt = capturedAt;
    }

    public static ScanImage create(
            ScanSession scanSession,
            ScanImageType imageType,
            ScanRegion region,
            String imageUrl
    ) {
        return ScanImage.builder()
                .scanSession(scanSession)
                .imageType(imageType)
                .region(region)
                .imageUrl(imageUrl)
                .capturedAt(LocalDateTime.now())
                .build();
    }
}
