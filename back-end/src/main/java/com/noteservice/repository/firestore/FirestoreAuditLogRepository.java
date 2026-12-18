package com.noteservice.repository.firestore;

import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.Query;
import com.google.cloud.firestore.QuerySnapshot;
import com.noteservice.model.AuditLog;
import com.noteservice.repository.AuditLogRepository;
import com.noteservice.repository.CounterRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Repository
@Profile("!test & !demo")
public class FirestoreAuditLogRepository implements AuditLogRepository {

    private static final String COLLECTION = "audit_logs";
    private final Firestore firestore;
    private final CounterRepository counterRepository;

    public FirestoreAuditLogRepository(Firestore firestore, CounterRepository counterRepository) {
        this.firestore = firestore;
        this.counterRepository = counterRepository;
    }

    @Override
    public AuditLog save(AuditLog log) {
        if (log.getId() == null) {
            log.setId(counterRepository.nextId("audit_logs"));
        }
        if (log.getCreatedAt() == null) {
            log.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
        }

        Map<String, Object> data = new HashMap<>();
        data.put("id", log.getId());
        data.put("userId", log.getUserId());
        data.put("action", log.getAction());
        data.put("targetType", log.getTargetType());
        data.put("targetId", log.getTargetId());
        data.put("details", log.getDetails());
        data.put("createdAt", FirestoreHelper.toTimestamp(log.getCreatedAt()));

        FirestoreHelper.await(firestore.collection(COLLECTION).document(String.valueOf(log.getId())).set(data));
        return log;
    }

    @Override
    public List<AuditLog> findByUserIdOrderByCreatedAtDesc(Long userId, int limit) {
        int safeLimit = Math.max(1, limit);
        Query query = firestore.collection(COLLECTION)
                .whereEqualTo("userId", userId)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(safeLimit);

        QuerySnapshot snapshot = FirestoreHelper.await(query.get());
        return snapshot.getDocuments().stream().map(this::fromSnapshot).toList();
    }

    private AuditLog fromSnapshot(DocumentSnapshot doc) {
        AuditLog log = new AuditLog();
        log.setId(doc.getLong("id") != null ? doc.getLong("id") : Long.parseLong(doc.getId()));
        log.setUserId(doc.getLong("userId"));
        log.setAction(doc.getString("action"));
        log.setTargetType(doc.getString("targetType"));
        log.setTargetId(doc.getLong("targetId"));
        log.setDetails(doc.getString("details"));
        log.setCreatedAt(FirestoreHelper.toLocalDateTime(doc.getTimestamp("createdAt")));
        return log;
    }
}
