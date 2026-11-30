package com.triagedeck.audit.service;

import com.triagedeck.audit.domain.AuditCommand;

public interface AuditWriter {
    void write(AuditCommand command);
}