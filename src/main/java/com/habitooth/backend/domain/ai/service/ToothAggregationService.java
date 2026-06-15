package com.habitooth.backend.domain.ai.service;

import com.habitooth.backend.domain.ai.entity.DetectionResult;
import com.habitooth.backend.domain.ai.entity.ToothStatus;
import com.habitooth.backend.domain.ai.repository.DetectionResultRepository;
import com.habitooth.backend.domain.ai.repository.ToothStatusRepository;
import com.habitooth.backend.domain.common.type.RiskLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
public class ToothAggregationService {
    private final DetectionResultRepository detectionResultRepository;
    private final ToothStatusRepository toothStatusRepository;

    public void aggregate(Long reportId) {

        List<DetectionResult> results =
                detectionResultRepository.findByScanImage_ScanSession_Id(reportId);

        Map<Integer, List<DetectionResult>> grouped =
                results.stream()
                        .collect(Collectors.groupingBy(DetectionResult::getToothNumber));

        for (Map.Entry<Integer, List<DetectionResult>> entry : grouped.entrySet()) {

            Integer toothNumber = entry.getKey();
            List<DetectionResult> list = entry.getValue();

            double maxConfidence = list.stream()
                    .mapToDouble(DetectionResult::getConfidence)
                    .max()
                    .orElse(0.0);

            double avgArea = list.stream()
                    .mapToDouble(DetectionResult::getAreaRatio)
                    .average()
                    .orElse(0.0);

            RiskLevel riskLevel = evaluateRisk(maxConfidence);

            ToothStatus status = ToothStatus.builder()
                    .reportId(reportId)
                    .toothNumber(toothNumber)
                    .riskLevel(riskLevel)
                    .plaqueRatio(avgArea)
                    .calculusRatio(avgArea)
                    .build();

            toothStatusRepository.save(status);
        }
    }

    private RiskLevel evaluateRisk(double confidence) {
        if (confidence > 0.8) return RiskLevel.DANGER;
        if (confidence > 0.5) return RiskLevel.CAUTION;
        return RiskLevel.NORMAL;
    }

}
