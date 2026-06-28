package com.habitooth.backend.domain.scan.service;

import com.habitooth.backend.domain.scan.converter.ScanConverter;
import com.habitooth.backend.domain.scan.dto.request.ScanImageUploadRequest;
import com.habitooth.backend.domain.scan.dto.request.ScanImageUploadRequestForSession;
import com.habitooth.backend.domain.scan.dto.response.ScanImageUploadResponse;
import com.habitooth.backend.domain.scan.entity.ScanImage;
import com.habitooth.backend.domain.scan.entity.ScanSession;
import com.habitooth.backend.domain.scan.repository.ScanImageRepository;
import com.habitooth.backend.domain.scan.repository.ScanSessionRepository;
import com.habitooth.backend.domain.scan.storage.ImageStorage;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import com.habitooth.backend.global.error.handler.ScanHandler;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;

@Service
@RequiredArgsConstructor
public class ScanImageService {
    private static final Logger log = LoggerFactory.getLogger(ScanImageService.class);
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

        try(InputStream is = file.getInputStream()){
            BufferedImage bufferedImage = ImageIO.read(is);
            int width = bufferedImage.getWidth();
            int height = bufferedImage.getHeight();
            scanImage.setWidth(width);
            scanImage.setHeight(height);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

        ScanImage savedImage = scanImageRepository.save(scanImage);

        return ScanConverter.toScanImageUploadResponseDTO(savedImage);
    }

    @Transactional
    public ScanImage uploadFileToExistingSession(
            Long sessionId,
            ScanImageUploadRequestForSession request,
            MultipartFile file
    ){
        // 1. 세션 조회
        ScanSession session = scanSessionRepository.findById(sessionId)
                .orElseThrow(() -> new ScanHandler(ErrorCode.SESSION_NOT_FOUND));

        log.debug("Uploading image to session {}", session);

        // 2. 파일 저장
        String directory = "scan/" + session.getId();
        String storedFilename = file.getOriginalFilename(); // 서버 저장 파일명 = 원본 파일명
        String imageUrl = imageStorage.store(file, directory);

        // 3. ScanImage 엔티티 생성
        ScanImage scanImage = ScanImage.create(
                session,
                request.getLightType(),
                request.getViewType(),
                imageUrl
        );

        try(InputStream is = file.getInputStream()){
            BufferedImage bufferedImage = ImageIO.read(is);
            int width = bufferedImage.getWidth();
            int height = bufferedImage.getHeight();
            scanImage.setWidth(width);
            scanImage.setHeight(height);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

        // 4. DB 저장
        return scanImageRepository.save(scanImage);
    }

    public ScanImage createImage(Long sessionId, ScanImageUploadRequestForSession request) {
        ScanSession session = scanSessionRepository.findById(sessionId)
                .orElseThrow(() -> new ScanHandler(ErrorCode.SESSION_NOT_FOUND));

        ScanImage image = ScanImage.create(
                session,
                request.getLightType(),
                request.getViewType(),
                request.getImageUrl()
        );

        return scanImageRepository.save(image);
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