package com.triagedeck.site.service;

/** 留言触发限流；由 api 层的 advice 映射为 429 RATE_LIMITED。 */
public class GuestbookRateLimitedException extends RuntimeException {
}
