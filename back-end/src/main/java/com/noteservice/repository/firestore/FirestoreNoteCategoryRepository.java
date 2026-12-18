package com.noteservice.repository.firestore;

import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.Query;
import com.google.cloud.firestore.QuerySnapshot;
import com.noteservice.model.NoteCategory;
import com.noteservice.repository.CounterRepository;
import com.noteservice.repository.NoteCategoryRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Repository
@Profile("!test & !demo")
public class FirestoreNoteCategoryRepository implements NoteCategoryRepository {

    private static final String COLLECTION = "note_categories";
    private final Firestore firestore;
    private final CounterRepository counterRepository;

    public FirestoreNoteCategoryRepository(Firestore firestore, CounterRepository counterRepository) {
        this.firestore = firestore;
        this.counterRepository = counterRepository;
    }

    @Override
    public NoteCategory save(NoteCategory category) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        if (category.getId() == null) {
            category.setId(counterRepository.nextId("note_categories"));
            if (category.getCreatedAt() == null) {
                category.setCreatedAt(now);
            }
        }
        category.setUpdatedAt(now);

        Map<String, Object> data = new HashMap<>();
        data.put("id", category.getId());
        data.put("name", category.getName());
        data.put("nameLower", category.getName() != null ? category.getName().trim().toLowerCase(Locale.ROOT) : "");
        data.put("userId", category.getUserId());
        data.put("createdAt", FirestoreHelper.toTimestamp(category.getCreatedAt()));
        data.put("updatedAt", FirestoreHelper.toTimestamp(category.getUpdatedAt()));

        FirestoreHelper.await(firestore.collection(COLLECTION).document(String.valueOf(category.getId())).set(data));
        return category;
    }

    @Override
    public List<NoteCategory> findByUserIdOrderByNameAsc(Long userId) {
        if (userId == null) {
            return List.of();
        }
        QuerySnapshot snapshot = FirestoreHelper.await(
                firestore.collection(COLLECTION)
                        .whereEqualTo("userId", userId)
                        .orderBy("name", Query.Direction.ASCENDING)
                        .get());
        return snapshot.getDocuments().stream().map(this::fromSnapshot).toList();
    }

    @Override
    public Optional<NoteCategory> findByIdAndUserId(Long id, Long userId) {
        if (id == null || userId == null) {
            return Optional.empty();
        }
        DocumentSnapshot doc = FirestoreHelper.await(
                firestore.collection(COLLECTION).document(String.valueOf(id)).get());
        if (!doc.exists()) {
            return Optional.empty();
        }
        NoteCategory cat = fromSnapshot(doc);
        return userId.equals(cat.getUserId()) ? Optional.of(cat) : Optional.empty();
    }

    @Override
    public Optional<NoteCategory> findByUserIdAndNameIgnoreCase(Long userId, String name) {
        if (userId == null || name == null) {
            return Optional.empty();
        }
        String nameLower = name.trim().toLowerCase(Locale.ROOT);
        QuerySnapshot snapshot = FirestoreHelper.await(
                firestore.collection(COLLECTION)
                        .whereEqualTo("userId", userId)
                        .whereEqualTo("nameLower", nameLower)
                        .limit(1)
                        .get());
        if (snapshot.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(fromSnapshot(snapshot.getDocuments().get(0)));
    }

    @Override
    public boolean existsByUserIdAndNameIgnoreCase(Long userId, String name) {
        return findByUserIdAndNameIgnoreCase(userId, name).isPresent();
    }

    @Override
    public boolean existsByUserIdAndNameIgnoreCaseAndIdNot(Long userId, String name, Long id) {
        if (userId == null || name == null) {
            return false;
        }
        String nameLower = name.trim().toLowerCase(Locale.ROOT);
        QuerySnapshot snapshot = FirestoreHelper.await(
                firestore.collection(COLLECTION)
                        .whereEqualTo("userId", userId)
                        .whereEqualTo("nameLower", nameLower)
                        .get());
        return snapshot.getDocuments().stream()
                .map(d -> d.getLong("id"))
                .anyMatch(docId -> docId != null && !docId.equals(id));
    }

    @Override
    public void delete(NoteCategory category) {
        if (category != null && category.getId() != null) {
            FirestoreHelper.await(
                    firestore.collection(COLLECTION).document(String.valueOf(category.getId())).delete());
        }
    }

    private NoteCategory fromSnapshot(DocumentSnapshot doc) {
        NoteCategory category = new NoteCategory();
        category.setId(doc.getLong("id") != null ? doc.getLong("id") : Long.parseLong(doc.getId()));
        category.setName(doc.getString("name"));
        category.setUserId(doc.getLong("userId"));
        category.setCreatedAt(FirestoreHelper.toLocalDateTime(doc.getTimestamp("createdAt")));
        category.setUpdatedAt(FirestoreHelper.toLocalDateTime(doc.getTimestamp("updatedAt")));
        return category;
    }
}
