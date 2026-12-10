package com.triagedeck.learn.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.UUID;

import com.triagedeck.learn.config.LearnProperties;

import jakarta.annotation.PostConstruct;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 试卷图片的本地落盘。数据库只存相对路径，根目录由 {@code app.learn.upload-dir} 决定，
 * compose 用命名卷挂载，因此容器重建不丢图（ADR-0037 §5）。
 *
 * <p>启动时校验目录可写：不可写直接失败并给出明确日志，不静默降级（AGENTS §10）。</p>
 */
@Component
public class LearnUploadStore {

    private static final Logger log = LoggerFactory.getLogger(LearnUploadStore.class);

    private final Path root;

    public LearnUploadStore(LearnProperties properties) {
        this.root = properties.uploadRoot();
    }

    @PostConstruct
    void initialize() {
        try {
            Files.createDirectories(root);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create learn upload dir: " + root, e);
        }
        if (!Files.isWritable(root)) {
            throw new IllegalStateException("Learn upload dir is not writable: " + root);
        }
        log.info("action=learn_upload_dir_ready path={}", root);
    }

    /** 保存图片，返回相对路径（数据库存这个值，不存绝对路径）。 */
    public String save(UUID taskId, int ordinal, String contentType, byte[] bytes) {
        String relative = taskId + "/" + ordinal + extensionOf(contentType);
        Path target = resolveInternal(relative);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, bytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write upload " + relative, e);
        }
        return relative;
    }

    public Path resolve(String relativePath) {
        Path path = resolveInternal(relativePath);
        if (!Files.isRegularFile(path)) {
            throw new IllegalArgumentException("Upload not found: " + relativePath);
        }
        return path;
    }

    public long size(String relativePath) {
        try {
            return Files.size(resolveInternal(relativePath));
        } catch (IOException e) {
            return 0L;
        }
    }

    public void deleteTask(UUID taskId) {
        Path dir = resolveInternal(taskId.toString());
        if (!Files.exists(dir)) {
            return;
        }
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    log.warn("action=learn_upload_delete_failed path={} reason={}",
                            path, e.getClass().getSimpleName());
                }
            });
        } catch (IOException e) {
            log.warn("action=learn_upload_delete_failed path={} reason={}",
                    dir, e.getClass().getSimpleName());
        }
    }

    /** 只允许根目录内的规范路径，阻断 ../ 穿越。 */
    private Path resolveInternal(String relativePath) {
        Path candidate = root.resolve(relativePath).normalize();
        if (!candidate.startsWith(root)) {
            throw new IllegalArgumentException("Invalid upload path: " + relativePath);
        }
        return candidate;
    }

    private static String extensionOf(String contentType) {
        if (contentType == null) {
            return ".jpg";
        }
        return switch (contentType.toLowerCase(Locale.ROOT)) {
            case "image/png" -> ".png";
            case "image/webp" -> ".webp";
            default -> ".jpg";
        };
    }
}
