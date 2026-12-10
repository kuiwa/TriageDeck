package com.triagedeck.site.api;

import java.util.List;

public record GuestbookMessagePage(
        List<GuestbookMessageView> items,
        long total,
        int page,
        int size) {
}
