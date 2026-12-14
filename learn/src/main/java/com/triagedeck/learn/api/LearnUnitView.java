package com.triagedeck.learn.api;

/** 教材根级单元选项（ADR-0050 §2）：unitNo 对应章节里的编号，label 用于下拉展示。 */
public record LearnUnitView(Integer unitNo, String label) {
}
