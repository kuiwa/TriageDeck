package com.triagedeck.learn.api;

/** 学习中心档案（未设置时 configured=false，前端引导填写）。 */
public record LearnProfileView(String displayName, String role, boolean configured) {
}
