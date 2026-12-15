package com.triagedeck.learn.config;

import java.nio.file.Path;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 学习中心配置。所有键都以 {@code app.learn} 为前缀，默认值保证镜像在不配置时也能工作
 * （AGENTS §10：默认配置随镜像发布，服务器可用环境变量覆盖）。
 */
@Component
@ConfigurationProperties(prefix = "app.learn")
public class LearnProperties {

    /** 图片落盘根目录；compose 挂命名卷，容器内默认 /var/lib/triagedeck/learn。 */
    private String uploadDir = "./learn-data";

    /** 单张图片上限（字节），默认 8MB。 */
    private long maxImageBytes = 8L * 1024 * 1024;

    /** 单个任务图片数上限。 */
    private int maxImagesPerTask = 9;

    /** 发给视觉模型的图片长边上限；超过则等比缩小（ADR-0049 §4）。 */
    private int modelImageMaxEdge = 2048;

    /** 管理员导入教材 JSON 的请求体上限（字节），默认 8MB（ADR-0039）。 */
    private long maxTextbookBytes = 8L * 1024 * 1024;

    /** 管理员上传 docx/pdf 解析的文件上限（字节），默认 100MB（ADR-0041）。 */
    private long maxDocumentBytes = 100L * 1024 * 1024;

    /** 解析 PDF 的最大页数，超出直接拒绝（避免解压/OCR 式的资源消耗）。 */
    private int maxParsePages = 1500;

    /** 解析 docx 时可接受的正文总字数上限，超出提示拆分（ADR-0041）。 */
    private int maxParseTextChars = 8_000_000;

    /** 单本教材允许 OCR 的扫描页数上限，超出直接失败并提示拆分（ADR-0042）。 */
    private int maxOcrPages = 300;

    /** OCR 时 PDF 页的渲染分辨率（dpi）：过低影响识别率，过高增加请求体（ADR-0042）。 */
    private int ocrDpi = 150;

    /** OCR 同时调用视觉模型的并发数（ADR-0042）。 */
    private int ocrConcurrency = 3;

    /** 单条切片字符上限（契约 §1.6）；默认 500 更利于中文 trigram 召回（ADR-0045 §6）。 */
    private int maxChunkChars = 500;

    /** 参考文件（MinerU 导出的 .md）上限，默认 8MB（ADR-0045 §1）。 */
    private long maxReferenceBytes = 8L * 1024 * 1024;

    /** 自动定位章节的最低相似度；低于该值不挂章节，避免「匹配不到也硬挂」（ADR-0045 §6）。 */
    private double recallMinScore = 0.15;

    /** 示例教材语料（classpath），首次启动时导入；置空可禁用。 */
    private String corpusResource = "classpath:learn/corpus/demo-textbooks.json";

    /** 教材召回切片数。 */
    private int recallLimit = 8;

    /** 任务停留在 ANALYZING 超过该时长即视为中断（服务重启恢复）。 */
    private Duration staleAnalysisAfter = Duration.ofMinutes(15);

    /** 学习中心前端地址，经 /runtime-config.js 下发给官网入口按钮；为空时隐藏入口。 */
    private String siteUrl = "";

    /** 红迹检测配置（ADR-0050 §0.2）。 */
    private RedInk redInk = new RedInk();

    /** DeepSeek OCR 配置（ADR-0050 §0.2）。 */
    private Ocr ocr = new Ocr();

    public static class RedInk {
        private boolean enabled = true;
        private int maxEdge = 1024;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMaxEdge() {
            return maxEdge;
        }

        public void setMaxEdge(int maxEdge) {
            this.maxEdge = maxEdge;
        }
    }

    public static class Ocr {
        private boolean enabled = true;
        private String baseUrl = "https://api.deepseek.com";
        private String apiKey = "";
        private String purpose = "rich_layout_recognition";
        private Duration timeout = Duration.ofSeconds(180);

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getPurpose() {
            return purpose;
        }

        public void setPurpose(String purpose) {
            this.purpose = purpose;
        }

        public Duration getTimeout() {
            return timeout;
        }

        public void setTimeout(Duration timeout) {
            this.timeout = timeout;
        }
    }

    public String getUploadDir() {
        return uploadDir;
    }

    public void setUploadDir(String uploadDir) {
        this.uploadDir = uploadDir;
    }

    public Path uploadRoot() {
        return Path.of(uploadDir).toAbsolutePath().normalize();
    }

    public long getMaxImageBytes() {
        return maxImageBytes;
    }

    public void setMaxImageBytes(long maxImageBytes) {
        this.maxImageBytes = maxImageBytes;
    }

    public int getMaxImagesPerTask() {
        return maxImagesPerTask;
    }

    public void setMaxImagesPerTask(int maxImagesPerTask) {
        this.maxImagesPerTask = maxImagesPerTask;
    }

    public int getModelImageMaxEdge() {
        return modelImageMaxEdge;
    }

    public void setModelImageMaxEdge(int modelImageMaxEdge) {
        this.modelImageMaxEdge = modelImageMaxEdge;
    }

    public long getMaxTextbookBytes() {
        return maxTextbookBytes;
    }

    public void setMaxTextbookBytes(long maxTextbookBytes) {
        this.maxTextbookBytes = maxTextbookBytes;
    }

    public long getMaxDocumentBytes() {
        return maxDocumentBytes;
    }

    public void setMaxDocumentBytes(long maxDocumentBytes) {
        this.maxDocumentBytes = maxDocumentBytes;
    }

    public int getMaxParsePages() {
        return maxParsePages;
    }

    public void setMaxParsePages(int maxParsePages) {
        this.maxParsePages = maxParsePages;
    }

    public int getMaxParseTextChars() {
        return maxParseTextChars;
    }

    public void setMaxParseTextChars(int maxParseTextChars) {
        this.maxParseTextChars = maxParseTextChars;
    }

    public int getMaxOcrPages() {
        return maxOcrPages;
    }

    public void setMaxOcrPages(int maxOcrPages) {
        this.maxOcrPages = maxOcrPages;
    }

    public int getOcrDpi() {
        return ocrDpi;
    }

    public void setOcrDpi(int ocrDpi) {
        this.ocrDpi = ocrDpi;
    }

    public int getOcrConcurrency() {
        return ocrConcurrency;
    }

    public void setOcrConcurrency(int ocrConcurrency) {
        this.ocrConcurrency = ocrConcurrency;
    }

    public int getMaxChunkChars() {
        return maxChunkChars;
    }

    public void setMaxChunkChars(int maxChunkChars) {
        this.maxChunkChars = maxChunkChars;
    }

    public long getMaxReferenceBytes() {
        return maxReferenceBytes;
    }

    public void setMaxReferenceBytes(long maxReferenceBytes) {
        this.maxReferenceBytes = maxReferenceBytes;
    }

    public double getRecallMinScore() {
        return recallMinScore;
    }

    public void setRecallMinScore(double recallMinScore) {
        this.recallMinScore = recallMinScore;
    }

    public String getCorpusResource() {
        return corpusResource;
    }

    public void setCorpusResource(String corpusResource) {
        this.corpusResource = corpusResource;
    }

    public int getRecallLimit() {
        return recallLimit;
    }

    public void setRecallLimit(int recallLimit) {
        this.recallLimit = recallLimit;
    }

    public Duration getStaleAnalysisAfter() {
        return staleAnalysisAfter;
    }

    public void setStaleAnalysisAfter(Duration staleAnalysisAfter) {
        this.staleAnalysisAfter = staleAnalysisAfter;
    }

    public String getSiteUrl() {
        return siteUrl;
    }

    public void setSiteUrl(String siteUrl) {
        this.siteUrl = siteUrl;
    }

    public RedInk getRedInk() {
        return redInk;
    }

    public void setRedInk(RedInk redInk) {
        this.redInk = redInk;
    }

    public Ocr getOcr() {
        return ocr;
    }

    public void setOcr(Ocr ocr) {
        this.ocr = ocr;
    }
}
