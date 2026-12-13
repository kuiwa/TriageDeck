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
 *
 * <p>{@code content} 上限 20000 字（契约 §1.6）：整节教材常超过 2000 字，入库时仍按
 * {@code app.learn.max-chunk-chars} 切成切片，检索不受影响。</p>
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

    /**
     * 章节节点。{@code pageFrom/pageTo} 只在输入带页码（MinerU JSON）时才有值，
     * 其余来源为 null（ADR-0045 §5）。
     */
    public record Chapter(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 64) String code,
            @Size(max = 1000) String description,
            @Size(max = 20000) String content,
            List<@Valid Chapter> children,
            List<@Valid KnowledgePoint> knowledgePoints,
            Integer pageFrom,
            Integer pageTo) {

        /** 兼容无页码的调用方（解析器、测试、手工 JSON）。 */
        public Chapter(String title, String code, String description, String content,
                       List<Chapter> children, List<KnowledgePoint> knowledgePoints) {
            this(title, code, description, content, children, knowledgePoints, null, null);
        }
    }

    public record KnowledgePoint(
            @NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 1000) String description) {
    }
}
