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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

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

        try (InputStream is = file.getInputStream()) {
            BufferedImage bufferedImage = ImageIO.read(is);

            if (bufferedImage != null) {
                int width = bufferedImage.getWidth();
                int height = bufferedImage.getHeight();
                scanImage.setWidth(width);
                scanImage.setHeight(height);
                log.info("[IMAGE_METADATA] 가로: {}, 세로: {} 정밀 확보 성공", width, height);
            } else {
                // 이미지 스트림이 오염되었거나 미지원 포맷일 때 기본 해상도로 Fallback 처리
                log.warn("[IMAGE_WARN] ImageIO 파싱 실패(Null). 기본 해상도(1920x1080)로 대체합니다. 파일명: {}", file.getOriginalFilename());
                scanImage.setWidth(1920);
                scanImage.setHeight(1080);
            }
        } catch (IOException e) {
            log.error("이미지 스트림 리딩 중 IO 장애 발생: {}", e.getMessage());
            // 크기를 못 읽더라도 비즈니스 릴리즈를 위해 기본값을 세팅하고 진행하거나 custom 예외 처리
            scanImage.setWidth(1920);
            scanImage.setHeight(1080);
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

        try (InputStream is = file.getInputStream()) {
            BufferedImage bufferedImage = ImageIO.read(is);

            if (bufferedImage != null) {
                int width = bufferedImage.getWidth();
                int height = bufferedImage.getHeight();
                scanImage.setWidth(width);
                scanImage.setHeight(height);
                log.info("[IMAGE_METADATA] 가로: {}, 세로: {} 정밀 확보 성공", width, height);
            } else {
                // 이미지 스트림이 오염되었거나 미지원 포맷일 때 기본 해상도로 Fallback 처리
                log.warn("[IMAGE_WARN] ImageIO 파싱 실패(Null). 기본 해상도(1920x1080)로 대체합니다. 파일명: {}", file.getOriginalFilename());
                scanImage.setWidth(1920);
                scanImage.setHeight(1080);
            }
        } catch (IOException e) {
            log.error("이미지 스트림 리딩 중 IO 장애 발생: {}", e.getMessage());
            // 크기를 못 읽더라도 비즈니스 릴리즈를 위해 기본값을 세팅하고 진행하거나 custom 예외 처리
            scanImage.setWidth(1920);
            scanImage.setHeight(1080);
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
    public ScanImage getScanImage(Long userId, Long scanImageId) {
        ScanImage scanImage = scanImageRepository.findById(scanImageId)
                .orElseThrow(() -> new AiAnalysisHandler(ErrorCode.SCAN_IMAGE_NOT_FOUND));

        if (!scanImage.getScanSession().getUserId().equals(userId)) {

            throw new AiAnalysisHandler(ErrorCode.FORBIDDEN);
        }
        return scanImage;
    }

    @Transactional(readOnly = true)
    public Resource getImageResource(Long userId, Long scanImageId) {
        ScanImage scanImage = getScanImage(userId, scanImageId);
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
    public String getImageFilename(Long userId, Long scanImageId) {
        ScanImage scanImage = getScanImage(userId, scanImageId);
        return imageStorage.getFilename(scanImage.getImageUrl());
    }

    public void deleteFile(String imageUrl) {
        try{
            Resource resource = imageStorage.loadAsResource(imageUrl);
            Path path = Paths.get(resource.getURI());
            Files.deleteIfExists(path);
            log.info("Deleted file: {}", path);
        }catch (Exception e) {
            log.error("Failed to delete file: {}", imageUrl, e);
        }
    }
}