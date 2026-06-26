package com.habitooth.backend.domain.scan.repository;

import com.habitooth.backend.domain.scan.entity.ScanSession;
import com.habitooth.backend.domain.common.type.ScanSessionStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ScanSessionRepository extends JpaRepository<ScanSession, Long> {

    List<ScanSession> findByUserIdAndDeletedAtIsNullOrderByStartedAtDesc(Long userId);

    List<ScanSession> findByUserIdAndStatusAndDeletedAtIsNull(Long userId, ScanSessionStatus status);

    Optional<ScanSession> findFirstByUserIdAndStatusAndDeletedAtIsNullOrderByStartedAtDesc(Long userId, ScanSessionStatus status);

    List<ScanSession> findTop2ByUserIdAndStatusAndDeletedAtIsNullOrderByStartedAtDesc(Long userId, ScanSessionStatus status);
}
