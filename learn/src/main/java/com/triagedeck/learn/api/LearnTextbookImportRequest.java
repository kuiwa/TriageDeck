package com.triagedeck.learn.api;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 管理员导入教材（教材元数据 + 章节树 + 知识点 + 可选切片）。
 * 切片为空时用「章节路径 + 知识点名称 + 描述」自动生成，保证检索有内容可召回。
 */
public record LearnTextbookImportRequest(
        @NotNull @Valid Textbook textbook,
        @NotEmpty @Valid List<Chapter> chapters) {

    public record Textbook(
            @NotBlank @Size(max = 32) String subject,
            @NotBlank @Size(max = 16) String grade,
            @Size(max = 64) String publisher,
            @Size(max = 32) String edition,
            @NotBlank @Size(max = 200) String title) {
    }

    public record Chapter(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 64) String code,
            @Size(max = 1000) String description,
            @Size(max = 2000) String content,
            List<@Valid Chapter> children,
            List<@Valid KnowledgePoint> knowledgePoints) {
    }

    public record KnowledgePoint(
            @NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 1000) String description) {
    }
}
