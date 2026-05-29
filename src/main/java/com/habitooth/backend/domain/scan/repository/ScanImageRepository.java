package com.habitooth.backend.domain.scan.repository;

import com.habitooth.backend.domain.scan.entity.ScanImage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ScanImageRepository extends JpaRepository<ScanImage, Long> {
    List<ScanImage> findByScanSessionId(Long sessionId);

    List<ScanImage> findByScanSessionIdAndImageType(Long scanId, ScanImage scanImage);

    Optional<ScanImage> findFirstByScanSessionIdAndImageTypeOrderByCapturedAtDesc(Long scanId, ScanImage scanImage);
}
