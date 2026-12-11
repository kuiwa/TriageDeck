package com.triagedeck.learn.domain;

/**
 * 教材文档解析任务的状态（ADR-0041）。
 *
 * <p>{@code PENDING} 已落盘待解析，{@code PARSING} 解析中，{@code READY} 草稿可校对，
 * {@code FAILED} 失败（原因见 {@code message}）。</p>
 */
public enum LearnTextbookJobStatus {
    PENDING,
    PARSING,
    READY,
    FAILED
}
