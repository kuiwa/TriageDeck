package com.triagedeck.learn.service;

import java.io.InputStream;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.learn.api.LearnTextbookImportRequest;
import com.triagedeck.learn.config.LearnProperties;
import com.triagedeck.learn.domain.TextbookSource;
import com.triagedeck.learn.repo.LearnTextbookRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

/**
 * 首次启动导入仓库自带的示例教材（自编内容，不含任何受版权保护的教材原文）。
 *
 * <p>幂等：按 {@code (subject, grade, publisher, edition)} 判断，已存在就跳过。
 * 语料文件存在但格式非法时启动失败（配置错误必须显式暴露，AGENTS §10）。</p>
 */
@Component
public class LearnCorpusLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LearnCorpusLoader.class);

    public record Corpus(List<LearnTextbookImportRequest> textbooks) {
    }

    private final LearnTextbookService textbookService;
    private final LearnTextbookRepository textbookRepository;
    private final LearnProperties properties;
    private final ResourceLoader resourceLoader;
    private final ObjectMapper objectMapper;

    public LearnCorpusLoader(LearnTextbookService textbookService,
                             LearnTextbookRepository textbookRepository,
                             LearnProperties properties,
                             ResourceLoader resourceLoader,
                             ObjectMapper objectMapper) {
        this.textbookService = textbookService;
        this.textbookRepository = textbookRepository;
        this.properties = properties;
        this.resourceLoader = resourceLoader;
        this.objectMapper = objectMapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        String location = properties.getCorpusResource();
        if (location == null || location.isBlank()) {
            return;
        }
        Resource resource = resourceLoader.getResource(location);
        if (!resource.exists()) {
            log.warn("action=learn_corpus_missing location={}", location);
            return;
        }
        Corpus corpus;
        try (InputStream in = resource.getInputStream()) {
            corpus = objectMapper.readValue(in, Corpus.class);
        } catch (Exception e) {
            throw new IllegalStateException("Invalid learn corpus: " + location, e);
        }
        if (corpus.textbooks() == null) {
            return;
        }
        int imported = 0;
        for (LearnTextbookImportRequest request : corpus.textbooks()) {
            LearnTextbookImportRequest.Textbook meta = request.textbook();
            boolean exists = textbookRepository.findIdByKey(
                    normalize(meta.subject()), normalize(meta.grade()),
                    normalize(meta.publisher()), normalize(meta.edition())).isPresent();
            if (exists) {
                continue;
            }
            textbookService.importTextbook("system", request, TextbookSource.BUILTIN);
            imported++;
        }
        if (imported > 0) {
            log.info("action=learn_corpus_imported textbooks={}", imported);
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value.strip();
    }
}
