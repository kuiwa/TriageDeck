package com.triagedeck.alert.domain;

import java.util.List;

/** 历史告警分页切片：当前页行 + 总数。 */
public record AlertHistorySlice(List<AlertHistoryRow> rows, long total) {
}
