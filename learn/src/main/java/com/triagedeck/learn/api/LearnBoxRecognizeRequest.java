package com.triagedeck.learn.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 批量重新识别标记框文字（ADR-0078 #149）；单框也走同一服务逻辑。 */
public record LearnBoxRecognizeRequest(
        @NotEmpty @Size(max = 8) List<@NotNull UUID> annotationIds,
        @Size(max = 8) List<@Valid Box> boxes) {

    public record Box(
            @NotNull UUID annotationId,
            @NotNull Double x,
            @NotNull Double y,
            @NotNull Double w,
            @NotNull Double h) {
    }
}
