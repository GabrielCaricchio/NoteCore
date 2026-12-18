package com.noteservice.repository.inmemory;

import com.noteservice.model.AuditLog;
import com.noteservice.repository.AuditLogRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

@Repository
@Profile({"test", "demo"})
public class InMemoryAuditLogRepository implements AuditLogRepository {

    private final ConcurrentHashMap<Long, AuditLog> store = new ConcurrentHashMap<>();
    private final InMemoryCounterRepository counterRepository;

    public InMemoryAuditLogRepository(InMemoryCounterRepository counterRepository) {
        this.counterRepository = counterRepository;
    }

    @Override
    public AuditLog save(AuditLog log) {
        if (log.getId() == null) {
            log.setId(counterRepository.nextId("audit_logs"));
        }
        if (log.getCreatedAt() == null) {
            log.setCreatedAt(LocalDateTime.now());
        }
        store.put(log.getId(), log);
        return log;
    }

    @Override
    public List<AuditLog> findByUserIdOrderByCreatedAtDesc(Long userId, int limit) {
        return store.values().stream()
                .filter(l -> Objects.equals(userId, l.getUserId()))
                .sorted(Comparator.comparing(AuditLog::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(AuditLog::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(Math.max(1, limit))
                .toList();
    }

    public void clear() {
        store.clear();
    }
}
