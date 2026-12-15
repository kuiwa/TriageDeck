package com.triagedeck.learn.service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.triagedeck.learn.api.LearnAnnotationView;
import com.triagedeck.learn.repo.LearnTaskRepository;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LearnStageReportServiceTest {

    private final LearnStageReportService service =
            new LearnStageReportService(null, null, null, null, null, null, "Asia/Shanghai");

    @Test
    void should_mark_repeated_chapters_in_template() {
        List<LearnTaskRepository.TaskRow> tasks = List.of(task(), task());
        List<LearnAnnotationView> annotations = List.of(
                annotation("1/4 比 1/8 大", "概念错误", "第三单元 分数的初步认识 / 3.2 比较几分之一的大小"),
                annotation("分母越大分数越大", "概念错误", "第三单元 分数的初步认识 / 3.2 比较几分之一的大小"));

        String markdown = service.template(tasks, annotations, List.of());

        assertThat(markdown).contains("统计 2 次作业，共 2 处错题");
        assertThat(markdown).contains("## 重复错误");
        assertThat(markdown).contains("3.2 比较几分之一的大小：2 次");
        assertThat(markdown).contains("## 下一步建议");
    }

    @Test
    void should_say_no_repetition_when_chapters_differ() {
        List<LearnAnnotationView> annotations = List.of(
                annotation("错一", "计算错误", "甲章节"),
                annotation("错二", "审题错误", "乙章节"));

        String markdown = service.template(List.of(task()), annotations, List.of());

        assertThat(markdown).contains("暂未发现同一知识点反复出错");
    }

    private static LearnTaskRepository.TaskRow task() {
        return new LearnTaskRepository.TaskRow(UUID.randomUUID(), "user-1", UUID.randomUUID(),
                UUID.randomUUID(), null, "", LocalDate.now(), "作业", "ANALYZED", 100, 1, 1, "", Instant.now(), Instant.now());
    }

    private static LearnAnnotationView annotation(String label, String errorType, String chapterPath) {
        return new LearnAnnotationView(UUID.randomUUID(), UUID.randomUUID(),
                0.1, 0.1, 0.2, 0.2, label, errorType, "未分类", "WRONG", "", UUID.randomUUID(), chapterPath,
                null, null, 0.7, "MODEL", "WRONG");
    }
}
