package com.triagedeck.alert.domain;

import java.util.List;

/** 活动告警分页切片：当前页行 + 总数。 */
public record AlertSlice(List<AlertRow> rows, long total) {
}
