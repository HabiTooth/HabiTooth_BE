package com.habitooth.backend.domain.history.service;

import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.repository.AnalysisResultRepository;
import com.habitooth.backend.domain.common.type.ScanSessionStatus;
import com.habitooth.backend.domain.common.type.ViewType;
import com.habitooth.backend.domain.history.dto.HistoryPeriodFilter;
import com.habitooth.backend.domain.history.dto.HistoryScoreFilter;
import com.habitooth.backend.domain.history.dto.response.HistoryListResponse;
import com.habitooth.backend.domain.history.dto.response.HistoryRecordItem;
import com.habitooth.backend.domain.history.dto.response.HistoryScoreTrendItem;
import com.habitooth.backend.domain.history.dto.response.HistoryTodayResponse;
import com.habitooth.backend.domain.scan.entity.ScanSession;
import com.habitooth.backend.domain.scan.repository.ScanSessionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("HistoryService - 측정일 단위 집계 (같은 날 다중 측정 중복 제거)")
class HistoryServiceTest {

    private static final long USER_ID = 1L;

    @Mock
    private ScanSessionRepository scanSessionRepository;
    @Mock
    private AnalysisResultRepository analysisResultRepository;

    private HistoryService historyService;

    /** 오늘 3회(15:00 / 10:00 / 08:00) + 어제 1회. startedAt DESC 정렬(레포지토리 계약). */
    private ScanSession todayLatest;   // id 13, 오늘 15:00
    private ScanSession todayMid;      // id 12, 오늘 10:00
    private ScanSession todayEarly;    // id 11, 오늘 08:00
    private ScanSession yesterday;     // id 5,  어제 09:00

    @BeforeEach
    void setUp() {
        historyService = new HistoryService(scanSessionRepository, analysisResultRepository);

        LocalDate today = LocalDate.now();
        LocalDate prev = today.minusDays(1);
        todayLatest = session(13L, today.atTime(15, 0));
        todayMid = session(12L, today.atTime(10, 0));
        todayEarly = session(11L, today.atTime(8, 0));
        yesterday = session(5L, prev.atTime(9, 0));

        when(scanSessionRepository.findAllByUserIdAndStatusAndPeriod(
                eq(USER_ID), eq(ScanSessionStatus.COMPLETED), any()))
                .thenReturn(List.of(todayLatest, todayMid, todayEarly, yesterday));
    }

    @Test
    @DisplayName("getList - 같은 날짜는 그날 최신 세션 1건만, totalCount 도 측정일 수 기준")
    void getList_collapsesSameDayToLatestSession() {
        when(analysisResultRepository.findLatestSuccessBySessionId(13L)).thenReturn(List.of(result(90.0)));
        when(analysisResultRepository.findLatestSuccessBySessionId(5L)).thenReturn(List.of(result(70.0)));

        HistoryListResponse response = historyService.getList(
                USER_ID, HistoryPeriodFilter.ALL, HistoryScoreFilter.ALL, 0, 15);

        assertThat(response.getTotalCount()).isEqualTo(2);
        assertThat(response.getItems())
                .extracting("sessionId")
                .containsExactly(13L, 5L);
        assertThat(response.getItems().get(0).getDate()).isEqualTo(LocalDate.now());
        assertThat(response.getItems().get(0).getScore()).isEqualTo(90);
    }

    @Test
    @DisplayName("getScoreTrend - 측정일 단위로 묶어 시간순 반환 (오늘 3회가 점 1개)")
    void getScoreTrend_onePointPerDate() {
        when(analysisResultRepository.findLatestSuccessBySessionId(13L)).thenReturn(List.of(result(90.0)));
        when(analysisResultRepository.findLatestSuccessBySessionId(5L)).thenReturn(List.of(result(70.0)));

        List<HistoryScoreTrendItem> items = historyService.getScoreTrend(USER_ID);

        assertThat(items)
                .extracting("sessionId")
                .containsExactly(5L, 13L); // 시간순(과거 → 현재)
    }

    @Test
    @DisplayName("getRecords - 측정일 단위 최신순, 오늘 기록은 그날 최신 세션(15:00)")
    void getRecords_oncePerDate() {
        when(analysisResultRepository.findLatestSuccessBySessionId(13L)).thenReturn(List.of(result(90.0)));
        when(analysisResultRepository.findLatestSuccessBySessionId(5L)).thenReturn(List.of(result(70.0)));

        List<HistoryRecordItem> items = historyService.getRecords(USER_ID);

        assertThat(items).extracting("sessionId").containsExactly(13L, 5L);
        assertThat(items.get(0).getTime()).isEqualTo(LocalTime.of(15, 0));
    }

    @Test
    @DisplayName("getToday - scoreDiff 는 오늘 이전 세션이 아니라 직전 측정일(어제)과 비교")
    void getToday_scoreDiffComparesPreviousDateNotPreviousSession() {
        when(analysisResultRepository.findLatestSuccessBySessionId(13L)).thenReturn(List.of(result(90.0)));
        when(analysisResultRepository.findLatestSuccessBySessionId(5L)).thenReturn(List.of(result(70.0)));

        HistoryTodayResponse response = historyService.getToday(USER_ID);

        assertThat(response.getSessionId()).isEqualTo(13L);
        assertThat(response.getScore()).isEqualTo(90);
        assertThat(response.getScoreDiff()).isEqualTo(20); // 90 - 70(어제), 오늘 10:00 세션과 비교했다면 다른 값
    }

    private ScanSession session(long id, LocalDateTime startedAt) {
        ScanSession session = ScanSession.builder()
                .userId(USER_ID)
                .deviceId(1L)
                .status(ScanSessionStatus.COMPLETED)
                .startedAt(startedAt)
                .build();
        ReflectionTestUtils.setField(session, "id", id);
        return session;
    }

    /** zoneScore 만 있는 결과 1건 → calcAvgScore 가 그대로 그 점수를 반환. */
    private AnalysisResult result(double zoneScore) {
        return AnalysisResult.builder()
                .zoneScore(zoneScore)
                .viewType(ViewType.UPPER_FRONT)
                .build();
    }
}
