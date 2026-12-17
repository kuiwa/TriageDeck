package com.triagedeck.learn.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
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
        deleteDirectory(taskId.toString());
        deleteDirectory("previews/" + taskId);
    }

    /** 保存从原图裁剪出的 OCR 图片块（ADR-0082 / 任务 159）。 */
    public String saveAsset(UUID taskId, UUID imageId, UUID assetId, byte[] bytes) {
        String relative = taskId + "/assets/" + imageId + "/" + assetId + ".jpg";
        Path target = resolveInternal(relative);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, bytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write asset " + relative, e);
        }
        return relative;
    }

    public void deleteImageAssets(UUID taskId, UUID imageId) {
        deleteDirectory(taskId + "/assets/" + imageId);
    }

    /** 预览图（ADR-0056 #88）：按需生成并缓存到预览目录，不改变原图存储路径。 */
    public Path previewPath(UUID taskId, UUID imageId) {
        return resolveInternal("previews/" + taskId + "/" + imageId + ".jpg");
    }

    public void savePreview(UUID taskId, UUID imageId, byte[] bytes) {
        Path target = previewPath(taskId, imageId);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, bytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            log.warn("action=learn_preview_write_failed taskId={} imageId={} reason={}",
                    taskId, imageId, e.getClass().getSimpleName());
        }
    }

    /** 教材文档上传目录（不放进任务图片目录，便于整体清理，ADR-0041）。 */
    private static final String JOB_ROOT = "textbook-jobs";
    /** 校对参考文件（MinerU 导出的 .md）：独立目录，避免被「解析结束即删原文件」清掉。 */
    private static final String REFERENCE_ROOT = "textbook-references";

    /**
     * 流式保存教材文档（不整本进堆），返回相对路径与实际字节数。
     * 超过 {@code limit} 立即中断并删除半成品。
     */
    public StoredFile saveJobDocument(UUID jobId, String extension, InputStream in, long limit) {
        String relative = JOB_ROOT + "/" + jobId + "/source" + extension;
        Path target = resolveInternal(relative);
        long total = 0;
        try {
            Files.createDirectories(target.getParent());
            try (OutputStream out = Files.newOutputStream(target,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
                byte[] chunk = new byte[64 * 1024];
                int read;
                while ((read = in.read(chunk)) != -1) {
                    total += read;
                    if (total > limit) {
                        throw new DocumentTooLargeException(total);
                    }
                    out.write(chunk, 0, read);
                }
            }
        } catch (IOException | RuntimeException e) {
            deleteDirectory(JOB_ROOT + "/" + jobId);
            throw e instanceof IOException io
                    ? new UncheckedIOException("Cannot write job document " + relative, io)
                    : (RuntimeException) e;
        }
        return new StoredFile(relative, total);
    }

    public Path resolveJobFile(String relativePath) {
        return resolve(relativePath);
    }

    /** 保存校对参考 Markdown（≤ limit 字节），返回相对路径。 */
    public StoredFile saveJobReference(UUID jobId, InputStream in, long limit) {
        String relative = REFERENCE_ROOT + "/" + jobId + "/reference.md";
        Path target = resolveInternal(relative);
        long total = 0;
        try {
            Files.createDirectories(target.getParent());
            try (OutputStream out = Files.newOutputStream(target,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
                byte[] chunk = new byte[64 * 1024];
                int read;
                while ((read = in.read(chunk)) != -1) {
                    total += read;
                    if (total > limit) {
                        throw new DocumentTooLargeException(total);
                    }
                    out.write(chunk, 0, read);
                }
            }
        } catch (IOException | RuntimeException e) {
            deleteDirectory(REFERENCE_ROOT + "/" + jobId);
            throw e instanceof IOException io
                    ? new UncheckedIOException("Cannot write job reference " + relative, io)
                    : (RuntimeException) e;
        }
        return new StoredFile(relative, total);
    }

    public Path resolveJobReference(String relativePath) {
        return resolve(relativePath);
    }

    /** 解析结束删原文件：参考文件要留到任务删除，供前端反复对照。 */
    public void deleteJobSource(UUID jobId) {
        deleteDirectory(JOB_ROOT + "/" + jobId);
    }

    public void deleteJob(UUID jobId) {
        deleteDirectory(JOB_ROOT + "/" + jobId);
        deleteDirectory(REFERENCE_ROOT + "/" + jobId);
    }

    /** 清理崩溃残留：解析结束即删文件，理论上这里只会有重启时的半成品。 */
    public int pruneStaleJobFiles(Duration olderThan) {
        Path root = resolveInternal(JOB_ROOT);
        if (!Files.isDirectory(root)) {
            return 0;
        }
        Instant cutoff = Instant.now().minus(olderThan);
        int removed = 0;
        try (var dirs = Files.list(root)) {
            for (Path dir : dirs.toList()) {
                FileTime modified = Files.getLastModifiedTime(dir);
                if (modified.toInstant().isAfter(cutoff)) {
                    continue;
                }
                deleteDirectory(JOB_ROOT + "/" + dir.getFileName());
                removed++;
            }
        } catch (IOException e) {
            log.warn("action=learn_job_prune_failed reason={}", e.getClass().getSimpleName());
        }
        return removed;
    }

    private void deleteDirectory(String relativePath) {
        Path dir = resolveInternal(relativePath);
        if (!Files.exists(dir)) {
            return;
        }
        try (var stream = Files.walk(dir)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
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

    /** 落盘结果：相对路径 + 实际字节数（数据库只存相对路径）。 */
    public record StoredFile(String relativePath, long byteSize) {
    }

    /** 流式拷贝时超过上限：由调用方转成 400，并已删除半成品。 */
    public static final class DocumentTooLargeException extends RuntimeException {

        private final long bytes;

        DocumentTooLargeException(long bytes) {
            super("document exceeds limit after " + bytes + " bytes");
            this.bytes = bytes;
        }

        public long bytes() {
            return bytes;
        }
    }
}
