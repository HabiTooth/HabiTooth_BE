package com.habitooth.backend.domain.scan.service;

import com.habitooth.backend.domain.scan.converter.ScanConverter;
import com.habitooth.backend.domain.scan.dto.ScanImageUploadRequest;
import com.habitooth.backend.domain.scan.dto.ScanImageUploadResponse;
import com.habitooth.backend.domain.scan.entity.ScanImage;
import com.habitooth.backend.domain.scan.entity.ScanSession;
import com.habitooth.backend.domain.scan.repository.ScanImageRepository;
import com.habitooth.backend.domain.scan.repository.ScanSessionRepository;
import com.habitooth.backend.domain.scan.storage.ImageStorage;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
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

    @Transactional(readOnly = true)
    public ScanImage getScanImage(Long scanImageId) {
        return scanImageRepository.findById(scanImageId)
                .orElseThrow(() -> new AiAnalysisHandler(ErrorCode.SCAN_IMAGE_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public Resource getImageResource(Long scanImageId) {
        ScanImage scanImage = getScanImage(scanImageId);
        Resource resource = imageStorage.loadAsResource(scanImage.getImageUrl());

        if(!resource.exists()){
            throw new AiAnalysisHandler(ErrorCode.SCAN_IMAGE_FILE_NOT_FOUND);
        }

        if(!resource.isReadable()){
            throw new AiAnalysisHandler(ErrorCode.SCAN_IMAGE_FILE_NOT_READABLE);
        }

        return resource;
    }

    @Transactional(readOnly = true)
    public String getImageFilename(Long scanImageId) {
        ScanImage scanImage = getScanImage(scanImageId);
        return imageStorage.getFilename(scanImage.getImageUrl());
    }
}