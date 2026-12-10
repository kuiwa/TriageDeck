package com.triagedeck.site.api;

/** 站点访问计数：今日（业务时区）与累计。 */
public record SiteVisitView(long today, long total) {
}
