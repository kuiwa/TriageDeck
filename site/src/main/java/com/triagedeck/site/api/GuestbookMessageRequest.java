package com.triagedeck.site.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 留言请求体：作者永远从 JWT 取，不接受客户端指定。 */
public record GuestbookMessageRequest(
        @NotBlank @Size(max = 1000) String content) {
}
