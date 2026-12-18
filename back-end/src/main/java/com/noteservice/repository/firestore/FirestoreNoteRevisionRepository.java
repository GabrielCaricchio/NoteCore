package com.noteservice.repository.firestore;

import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.Query;
import com.google.cloud.firestore.QuerySnapshot;
import com.noteservice.model.ChecklistItem;
import com.noteservice.model.NoteRevision;
import com.noteservice.model.NoteType;
import com.noteservice.repository.CounterRepository;
import com.noteservice.repository.NoteRevisionRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Repository
@Profile("!test & !demo")
public class FirestoreNoteRevisionRepository implements NoteRevisionRepository {

    private static final String COLLECTION = "note_revisions";
    private final Firestore firestore;
    private final CounterRepository counterRepository;

    public FirestoreNoteRevisionRepository(Firestore firestore, CounterRepository counterRepository) {
        this.firestore = firestore;
        this.counterRepository = counterRepository;
    }

    @Override
    public NoteRevision save(NoteRevision revision) {
        if (revision.getId() == null) {
            revision.setId(counterRepository.nextId("note_revisions"));
        }
        if (revision.getSavedAt() == null) {
            revision.setSavedAt(LocalDateTime.now(ZoneOffset.UTC));
        }

        Map<String, Object> data = new HashMap<>();
        data.put("id", revision.getId());
        data.put("noteId", revision.getNoteId());
        data.put("userId", revision.getUserId());
        data.put("noteType", revision.getNoteType() != null ? revision.getNoteType().name() : null);
        data.put("title", revision.getTitle());
        data.put("category", revision.getCategory());
        data.put("author", revision.getAuthor());
        data.put("tags", revision.getTags() != null ? new ArrayList<>(revision.getTags()) : List.of());
        data.put("content", revision.getContent());
        if (revision.getItems() != null) {
            List<Map<String, Object>> items = new ArrayList<>();
            for (ChecklistItem item : revision.getItems()) {
                Map<String, Object> m = new HashMap<>();
                m.put("text", item.getText());
                m.put("done", item.isDone());
                items.add(m);
            }
            data.put("items", items);
        } else {
            data.put("items", null);
        }
        data.put("urgency", revision.getUrgency());
        data.put("favorite", revision.isFavorite());
        data.put("deleted", revision.isDeleted());
        data.put("completed", revision.isCompleted());
        data.put("savedAt", FirestoreHelper.toTimestamp(revision.getSavedAt()));

        FirestoreHelper.await(firestore.collection(COLLECTION).document(String.valueOf(revision.getId())).set(data));
        return revision;
    }

    @Override
    public List<NoteRevision> findByNoteIdAndUserIdOrderBySavedAtDesc(Long noteId, Long userId) {
        if (noteId == null || userId == null) {
            return List.of();
        }
        QuerySnapshot snapshot = FirestoreHelper.await(
                firestore.collection(COLLECTION)
                        .whereEqualTo("noteId", noteId)
                        .whereEqualTo("userId", userId)
                        .orderBy("savedAt", Query.Direction.DESCENDING)
                        .get());
        return snapshot.getDocuments().stream().map(this::fromSnapshot).toList();
    }

    private NoteRevision fromSnapshot(DocumentSnapshot doc) {
        NoteRevision rev = new NoteRevision();
        rev.setId(doc.getLong("id") != null ? doc.getLong("id") : Long.parseLong(doc.getId()));
        rev.setNoteId(doc.getLong("noteId"));
        rev.setUserId(doc.getLong("userId"));
        String typeStr = doc.getString("noteType");
        if (typeStr != null) {
            rev.setNoteType(NoteType.valueOf(typeStr));
        }
        rev.setTitle(doc.getString("title"));
        rev.setCategory(doc.getString("category"));
        rev.setAuthor(doc.getString("author"));

        Object rawTags = doc.get("tags");
        if (rawTags instanceof List<?> list) {
            Set<String> tags = new LinkedHashSet<>();
            for (Object item : list) {
                if (item != null) {
                    tags.add(String.valueOf(item));
                }
            }
            rev.setTags(tags);
        }

        rev.setContent(doc.getString("content"));
        Object rawItems = doc.get("items");
        if (rawItems instanceof List<?> list) {
            List<ChecklistItem> parsed = new ArrayList<>();
            for (Object entry : list) {
                if (entry instanceof Map<?, ?> map) {
                    String text = map.get("text") != null ? String.valueOf(map.get("text")) : "";
                    boolean done = Boolean.TRUE.equals(map.get("done"));
                    parsed.add(new ChecklistItem(text, done));
                }
            }
            rev.setItems(parsed);
        }

        rev.setUrgency(doc.getString("urgency"));
        rev.setFavorite(Boolean.TRUE.equals(doc.getBoolean("favorite")));
        rev.setDeleted(Boolean.TRUE.equals(doc.getBoolean("deleted")));
        rev.setCompleted(Boolean.TRUE.equals(doc.getBoolean("completed")));
        rev.setSavedAt(FirestoreHelper.toLocalDateTime(doc.getTimestamp("savedAt")));
        return rev;
    }
}
