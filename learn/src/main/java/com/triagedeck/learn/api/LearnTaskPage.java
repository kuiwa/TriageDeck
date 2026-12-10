package com.triagedeck.learn.api;

import java.util.List;

public record LearnTaskPage(List<LearnTaskSummaryView> items, long total, int page, int size) {
}
