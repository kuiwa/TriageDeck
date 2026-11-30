package com.triagedeck.alert.domain;

import java.time.Instant;
import java.util.UUID;

/** {@code alert_event} 的一行（详情页证据链，repo 层输出）。 */
public record AlertEventRow(
        UUID id,
        Instant occurredAt,
        Severity severity,
        String message,
        String ingress) {
}
