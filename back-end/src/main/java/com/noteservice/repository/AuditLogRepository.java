package com.noteservice.repository;

import com.noteservice.model.AuditLog;

import java.util.List;

public interface AuditLogRepository {
    AuditLog save(AuditLog log);
    List<AuditLog> findByUserIdOrderByCreatedAtDesc(Long userId, int limit);
}
