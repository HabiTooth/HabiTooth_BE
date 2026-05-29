package com.habitooth.backend.domain.scan.service;

import com.habitooth.backend.domain.scan.converter.ScanConverter;
import com.habitooth.backend.domain.scan.dto.ScanImageUploadRequest;
import com.habitooth.backend.domain.scan.dto.ScanImageUploadResponse;
import com.habitooth.backend.domain.scan.entity.ScanImage;
import com.habitooth.backend.domain.scan.entity.ScanSession;
import com.habitooth.backend.domain.scan.repository.ScanImageRepository;
import com.habitooth.backend.domain.scan.repository.ScanSessionRepository;
import com.habitooth.backend.domain.scan.storage.ImageStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
public class ScanImageService {
    private final ScanSessionRepository scanSessionRepository;
    private final ScanImageRepository scanImageRepository;
    private final ImageStorage imageStorage;

    @Transactional
    public ScanImageUploadResponse uploadImage(
            ScanImageUploadRequest request,
            MultipartFile file
    ){
        ScanSession scanSession = ScanConverter.toScanSession(request);
        ScanSession savedSession = scanSessionRepository.save(scanSession);

        String directory = "scan/" + savedSession.getId();
        String imageUrl = imageStorage.store(file, directory);

        ScanImage scanImage = ScanConverter.toScanImage(
                savedSession,
                request,
                imageUrl
        );

        ScanImage savedImage = scanImageRepository.save(scanImage);

        return ScanConverter.toScanImageUploadResponseDTO(savedImage);
    }
}
