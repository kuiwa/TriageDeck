package com.triagedeck.learn.api;

/** 学习中心档案（未设置时 configured=false，前端引导填写）。userId 为 JWT subject，用于管理其下档案（ADR-0069 #115）。 */
public record LearnProfileView(String userId, String displayName, String role, boolean configured) {
}
