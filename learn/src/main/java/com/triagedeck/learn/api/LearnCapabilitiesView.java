package com.triagedeck.learn.api;

/** 学习中心当前用户的能力（前端据此显隐管理区；真正的边界仍是 Casbin）。 */
public record LearnCapabilitiesView(boolean canCurate, boolean canConfigure) {
}
