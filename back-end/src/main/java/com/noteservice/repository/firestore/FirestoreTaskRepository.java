package com.noteservice.repository.firestore;

import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.Query;
import com.google.cloud.firestore.QuerySnapshot;
import com.noteservice.repository.CounterRepository;
import com.noteservice.task.Task;
import com.noteservice.task.TaskRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
@Profile("!test & !demo")
public class FirestoreTaskRepository implements TaskRepository {

    private static final String COLLECTION = "tasks";
    private final Firestore firestore;
    private final CounterRepository counterRepository;

    public FirestoreTaskRepository(Firestore firestore, CounterRepository counterRepository) {
        this.firestore = firestore;
        this.counterRepository = counterRepository;
    }

    @Override
    public Task save(Task task) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        if (task.getId() == null) {
            task.setId(counterRepository.nextId("tasks"));
            if (task.getCreatedAt() == null) {
                task.setCreatedAt(now);
            }
        }
        task.setUpdatedAt(now);

        Map<String, Object> data = new HashMap<>();
        data.put("id", task.getId());
        data.put("title", task.getTitle());
        data.put("relatedNoteId", task.getRelatedNoteId());
        data.put("date", task.getDate());
        data.put("status", task.getStatus());
        data.put("userId", task.getUserId());
        data.put("createdAt", FirestoreHelper.toTimestamp(task.getCreatedAt()));
        data.put("updatedAt", FirestoreHelper.toTimestamp(task.getUpdatedAt()));

        FirestoreHelper.await(firestore.collection(COLLECTION).document(String.valueOf(task.getId())).set(data));
        return task;
    }

    @Override
    public List<Task> findByUserIdOrderByCreatedAtDesc(Long userId) {
        if (userId == null) {
            return List.of();
        }
        QuerySnapshot snapshot = FirestoreHelper.await(
                firestore.collection(COLLECTION)
                        .whereEqualTo("userId", userId)
                        .orderBy("createdAt", Query.Direction.DESCENDING)
                        .get());
        return snapshot.getDocuments().stream().map(this::fromSnapshot).toList();
    }

    @Override
    public Optional<Task> findByIdAndUserId(Long id, Long userId) {
        if (id == null || userId == null) {
            return Optional.empty();
        }
        DocumentSnapshot doc = FirestoreHelper.await(
                firestore.collection(COLLECTION).document(String.valueOf(id)).get());
        if (!doc.exists()) {
            return Optional.empty();
        }
        Task task = fromSnapshot(doc);
        return userId.equals(task.getUserId()) ? Optional.of(task) : Optional.empty();
    }

    @Override
    public void delete(Task task) {
        if (task != null && task.getId() != null) {
            FirestoreHelper.await(
                    firestore.collection(COLLECTION).document(String.valueOf(task.getId())).delete());
        }
    }

    private Task fromSnapshot(DocumentSnapshot doc) {
        Task task = new Task();
        task.setId(doc.getLong("id") != null ? doc.getLong("id") : Long.parseLong(doc.getId()));
        task.setTitle(doc.getString("title"));
        task.setRelatedNoteId(doc.getLong("relatedNoteId"));
        task.setDate(doc.getString("date"));
        task.setStatus(doc.getString("status") != null ? doc.getString("status") : "pendente");
        task.setUserId(doc.getLong("userId"));
        task.setCreatedAt(FirestoreHelper.toLocalDateTime(doc.getTimestamp("createdAt")));
        task.setUpdatedAt(FirestoreHelper.toLocalDateTime(doc.getTimestamp("updatedAt")));
        return task;
    }
}
