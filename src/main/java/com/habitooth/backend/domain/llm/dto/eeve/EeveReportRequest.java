package com.habitooth.backend.domain.llm.dto.eeve;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
public class EeveReportRequest {

    private List<EeveIssue> issues;
    private List<List<Object>> prevIssues;
}
