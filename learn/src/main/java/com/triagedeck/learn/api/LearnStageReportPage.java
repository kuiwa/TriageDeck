package com.triagedeck.learn.api;

import java.util.List;

public record LearnStageReportPage(List<LearnStageReportView> items, long total, int page, int size) {
}
