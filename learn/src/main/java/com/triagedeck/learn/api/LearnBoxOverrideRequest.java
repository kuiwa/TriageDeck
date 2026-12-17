package com.triagedeck.learn.api;

/** 单框重新识别时可选传入当前未保存的框坐标（ADR-0078 #149）。 */
public record LearnBoxOverrideRequest(
        Double x,
        Double y,
        Double w,
        Double h) {
}
