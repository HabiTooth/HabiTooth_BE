package com.habitooth.backend.domain.llm.client;

import com.habitooth.backend.domain.llm.dto.LlmIssueInput;
import com.habitooth.backend.domain.llm.dto.LlmPrevIssueInput;
import com.habitooth.backend.domain.llm.dto.LlmReportResult;

import java.util.List;

public interface LlmReportClient {

    LlmReportResult generateReport(List<LlmIssueInput> issues, List<LlmPrevIssueInput> prevIssues);
}
