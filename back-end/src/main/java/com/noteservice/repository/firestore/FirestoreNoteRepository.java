package com.noteservice.repository.firestore;

import com.google.cloud.Timestamp;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.Query;
import com.google.cloud.firestore.QuerySnapshot;
import com.google.cloud.firestore.WriteBatch;
import com.noteservice.model.ChecklistItem;
import com.noteservice.model.ChecklistNote;
import com.noteservice.model.CodeNote;
import com.noteservice.model.MarkdownNote;
import com.noteservice.model.Note;
import com.noteservice.model.NoteType;
import com.noteservice.model.TextNote;
import com.noteservice.repository.CounterRepository;
import com.noteservice.repository.NoteRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Repository
@Profile("!test & !demo")
public class FirestoreNoteRepository implements NoteRepository {

    private static final String COLLECTION = "notes";
    private final Firestore firestore;
    private final CounterRepository counterRepository;

    @Value("${notecore.trash.retention-days:30}")
    private int retentionDays = 30;

    public FirestoreNoteRepository(Firestore firestore, CounterRepository counterRepository) {
        this.firestore = firestore;
        this.counterRepository = counterRepository;
    }

    @Override
    public Note save(Note note) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        if (note.getId() == null) {
            note.setId(counterRepository.nextId("notes"));
            if (note.getCreatedAt() == null) {
                note.setCreatedAt(now);
            }
        }
        note.setUpdatedAt(now);

        if (note.isDeleted()) {
            if (note.getDeletedAt() == null) {
                note.setDeletedAt(now);
            }
            if (note.getPurgeAt() == null) {
                note.setPurgeAt(note.getDeletedAt().plusDays(retentionDays));
            }
        } else {
            note.setDeletedAt(null);
            note.setPurgeAt(null);
        }

        Map<String, Object> data = toDocument(note);
        FirestoreHelper.await(firestore.collection(COLLECTION).document(String.valueOf(note.getId())).set(data));
        return note;
    }

    @Override
    public Optional<Note> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        DocumentSnapshot doc = FirestoreHelper.await(
                firestore.collection(COLLECTION).document(String.valueOf(id)).get());
        return doc.exists() ? Optional.of(fromSnapshot(doc)) : Optional.empty();
    }

    @Override
    public Optional<Note> findByIdAndUserId(Long id, Long userId) {
        if (id == null || userId == null) {
            return Optional.empty();
        }
        return findById(id).filter(n -> userId.equals(n.getUserId()));
    }

    @Override
    public List<Note> findByUserId(Long userId) {
        if (userId == null) {
            return List.of();
        }
        QuerySnapshot snapshot = FirestoreHelper.await(
                firestore.collection(COLLECTION).whereEqualTo("userId", userId).get());
        return snapshot.getDocuments().stream().map(this::fromSnapshot).toList();
    }

    @Override
    public List<Note> findByUserIdAndDeletedFalse(Long userId) {
        if (userId == null) {
            return List.of();
        }
        QuerySnapshot snapshot = FirestoreHelper.await(
                firestore.collection(COLLECTION)
                        .whereEqualTo("userId", userId)
                        .whereEqualTo("deleted", false)
                        .get());
        return snapshot.getDocuments().stream().map(this::fromSnapshot).toList();
    }

    @Override
    public Page<Note> findByUserIdAndDeletedFalse(Long userId, Pageable pageable) {
        List<Note> notes = findByUserIdAndDeletedFalse(userId);
        return toPage(notes, pageable);
    }

    @Override
    public List<Note> findByUserIdAndDeletedTrue(Long userId) {
        if (userId == null) {
            return List.of();
        }
        QuerySnapshot snapshot = FirestoreHelper.await(
                firestore.collection(COLLECTION)
                        .whereEqualTo("userId", userId)
                        .whereEqualTo("deleted", true)
                        .get());
        return snapshot.getDocuments().stream().map(this::fromSnapshot).toList();
    }

    @Override
    public boolean existsByTitleIgnoreCaseAndUserId(String title, Long userId) {
        if (title == null || userId == null) {
            return false;
        }
        String titleLower = title.trim().toLowerCase(Locale.ROOT);
        QuerySnapshot snapshot = FirestoreHelper.await(
                firestore.collection(COLLECTION)
                        .whereEqualTo("userId", userId)
                        .whereEqualTo("titleLower", titleLower)
                        .limit(1)
                        .get());
        return !snapshot.isEmpty();
    }

    @Override
    public boolean existsByTitleIgnoreCaseAndIdNotAndUserId(String title, Long id, Long userId) {
        if (title == null || userId == null) {
            return false;
        }
        String titleLower = title.trim().toLowerCase(Locale.ROOT);
        QuerySnapshot snapshot = FirestoreHelper.await(
                firestore.collection(COLLECTION)
                        .whereEqualTo("userId", userId)
                        .whereEqualTo("titleLower", titleLower)
                        .get());
        return snapshot.getDocuments().stream()
                .map(d -> d.getLong("id"))
                .anyMatch(docId -> docId != null && !docId.equals(id));
    }

    @Override
    public Page<Note> searchByUser(Long userId, String query, Pageable pageable) {
        if (userId == null) {
            return Page.empty(pageable);
        }
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Note> active = findByUserIdAndDeletedFalse(userId);
        List<Note> matched = active.stream()
                .filter(n -> q.isEmpty() || matchesQuery(n, q))
                .toList();
        return toPage(matched, pageable);
    }

    private boolean matchesQuery(Note n, String q) {
        if (n.getTitle() != null && n.getTitle().toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        if (n.getAuthor() != null && n.getAuthor().toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        if (n.getCategory() != null && n.getCategory().toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        return n.getTags() != null && n.getTags().stream()
                .anyMatch(t -> t != null && t.toLowerCase(Locale.ROOT).contains(q));
    }

    @Override
    public Page<Note> filterByUser(Long userId, NoteType type, String category, String author, String tag, Pageable pageable) {
        if (userId == null) {
            return Page.empty(pageable);
        }
        Query q = firestore.collection(COLLECTION)
                .whereEqualTo("userId", userId)
                .whereEqualTo("deleted", false);

        if (type != null) {
            q = q.whereEqualTo("noteType", type.name());
        } else if (category != null && !category.isBlank()) {
            q = q.whereEqualTo("categoryLower", category.trim().toLowerCase(Locale.ROOT));
        } else if (tag != null && !tag.isBlank()) {
            q = q.whereArrayContains("tags", tag.trim().toLowerCase(Locale.ROOT));
        }

        QuerySnapshot snapshot = FirestoreHelper.await(q.get());
        List<Note> candidates = snapshot.getDocuments().stream()
                .map(this::fromSnapshot)
                .filter(n -> type == null || n.getType() == type)
                .filter(n -> category == null || category.isBlank()
                        || (n.getCategory() != null && n.getCategory().equalsIgnoreCase(category.trim())))
                .filter(n -> author == null || author.isBlank()
                        || (n.getAuthor() != null && n.getAuthor().toLowerCase(Locale.ROOT).contains(author.trim().toLowerCase(Locale.ROOT))))
                .filter(n -> tag == null || tag.isBlank()
                        || (n.getTags() != null && n.getTags().stream().anyMatch(t -> t.equalsIgnoreCase(tag.trim()))))
                .toList();

        return toPage(candidates, pageable);
    }

    @Override
    public List<String> findAllDistinctTagsByUserId(Long userId) {
        return findByUserIdAndDeletedFalse(userId).stream()
                .flatMap(n -> n.getTags().stream())
                .distinct()
                .sorted()
                .toList();
    }

    @Override
    public List<String> findAllDistinctCategoriesByUserId(Long userId) {
        return findByUserIdAndDeletedFalse(userId).stream()
                .map(Note::getCategory)
                .filter(c -> c != null && !c.isBlank())
                .distinct()
                .sorted()
                .toList();
    }

    @Override
    public List<Note> findExpiredTrash(Instant now) {
        Timestamp nowTs = FirestoreHelper.toTimestamp(now);
        QuerySnapshot byPurgeAt = FirestoreHelper.await(
                firestore.collection(COLLECTION)
                        .whereEqualTo("deleted", true)
                        .whereLessThanOrEqualTo("purgeAt", nowTs)
                        .get());

        Map<Long, Note> results = new HashMap<>();
        for (DocumentSnapshot doc : byPurgeAt.getDocuments()) {
            Note note = fromSnapshot(doc);
            results.put(note.getId(), note);
        }

        Timestamp legacyCutoff = FirestoreHelper.toTimestamp(
                LocalDateTime.ofInstant(now, ZoneOffset.UTC).minusDays(retentionDays));
        QuerySnapshot byDeletedAt = FirestoreHelper.await(
                firestore.collection(COLLECTION)
                        .whereEqualTo("deleted", true)
                        .whereLessThan("deletedAt", legacyCutoff)
                        .get());
        for (DocumentSnapshot doc : byDeletedAt.getDocuments()) {
            Note note = fromSnapshot(doc);
            results.putIfAbsent(note.getId(), note);
        }

        return new ArrayList<>(results.values());
    }

    @Override
    public List<Note> findDeletedWithoutDeletedAt() {
        QuerySnapshot snapshot = FirestoreHelper.await(
                firestore.collection(COLLECTION)
                        .whereEqualTo("deleted", true)
                        .get());
        return snapshot.getDocuments().stream()
                .map(this::fromSnapshot)
                .filter(n -> n.getDeletedAt() == null)
                .toList();
    }

    @Override
    public void delete(Note note) {
        if (note != null && note.getId() != null) {
            FirestoreHelper.await(
                    firestore.collection(COLLECTION).document(String.valueOf(note.getId())).delete());
        }
    }

    @Override
    public void deleteAll(Collection<Note> notes) {
        if (notes == null || notes.isEmpty()) {
            return;
        }
        WriteBatch batch = firestore.batch();
        int count = 0;
        for (Note note : notes) {
            if (note != null && note.getId() != null) {
                batch.delete(firestore.collection(COLLECTION).document(String.valueOf(note.getId())));
                count++;
                if (count == 450) {
                    FirestoreHelper.await(batch.commit());
                    batch = firestore.batch();
                    count = 0;
                }
            }
        }
        if (count > 0) {
            FirestoreHelper.await(batch.commit());
        }
    }

    private Map<String, Object> toDocument(Note note) {
        Map<String, Object> data = new HashMap<>();
        data.put("id", note.getId());
        data.put("noteType", note.getType().name());
        data.put("title", note.getTitle());
        data.put("titleLower", note.getTitle() != null ? note.getTitle().trim().toLowerCase(Locale.ROOT) : "");
        data.put("category", note.getCategory());
        data.put("categoryLower", note.getCategory() != null ? note.getCategory().trim().toLowerCase(Locale.ROOT) : null);
        data.put("author", note.getAuthor());
        data.put("authorLower", note.getAuthor() != null ? note.getAuthor().trim().toLowerCase(Locale.ROOT) : null);
        data.put("tags", note.getTags() != null ? new ArrayList<>(note.getTags()) : List.of());

        if (note instanceof TextNote textNote) {
            data.put("content", textNote.getContent());
            data.put("items", null);
        } else if (note instanceof MarkdownNote markdownNote) {
            data.put("content", markdownNote.getMarkdown());
            data.put("items", null);
        } else if (note instanceof CodeNote codeNote) {
            data.put("content", codeNote.getCode());
            data.put("items", null);
        } else if (note instanceof ChecklistNote checklistNote) {
            data.put("content", null);
            List<Map<String, Object>> itemMaps = new ArrayList<>();
            if (checklistNote.getItems() != null) {
                for (ChecklistItem item : checklistNote.getItems()) {
                    Map<String, Object> m = new HashMap<>();
                    m.put("text", item.getText());
                    m.put("done", item.isDone());
                    itemMaps.add(m);
                }
            }
            data.put("items", itemMaps);
        }

        data.put("favorite", note.isFavorite());
        data.put("deleted", note.isDeleted());
        data.put("completed", note.isCompleted());
        data.put("deletedAt", FirestoreHelper.toTimestamp(note.getDeletedAt()));
        data.put("purgeAt", FirestoreHelper.toTimestamp(note.getPurgeAt()));
        data.put("urgency", note.getUrgency());
        data.put("userId", note.getUserId());
        data.put("createdAt", FirestoreHelper.toTimestamp(note.getCreatedAt()));
        data.put("updatedAt", FirestoreHelper.toTimestamp(note.getUpdatedAt()));
        return data;
    }

    @SuppressWarnings("unchecked")
    private Note fromSnapshot(DocumentSnapshot doc) {
        String typeStr = doc.getString("noteType");
        NoteType noteType = typeStr != null ? NoteType.valueOf(typeStr) : NoteType.TEXT;

        Note note = switch (noteType) {
            case TEXT -> {
                TextNote t = new TextNote();
                t.setContent(doc.getString("content"));
                yield t;
            }
            case MARKDOWN -> {
                MarkdownNote m = new MarkdownNote();
                m.setMarkdown(doc.getString("content"));
                yield m;
            }
            case CODE -> {
                CodeNote c = new CodeNote();
                c.setCode(doc.getString("content"));
                yield c;
            }
            case CHECKLIST -> {
                ChecklistNote chk = new ChecklistNote();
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
                    chk.setItems(parsed);
                }
                yield chk;
            }
        };

        note.setId(doc.getLong("id") != null ? doc.getLong("id") : Long.parseLong(doc.getId()));
        note.setTitle(doc.getString("title"));
        note.setCategory(doc.getString("category"));
        note.setAuthor(doc.getString("author"));

        Object rawTags = doc.get("tags");
        if (rawTags instanceof List<?> list) {
            Set<String> tags = new LinkedHashSet<>();
            for (Object item : list) {
                if (item != null) {
                    tags.add(String.valueOf(item));
                }
            }
            note.setTags(tags);
        }

        note.setFavorite(Boolean.TRUE.equals(doc.getBoolean("favorite")));
        note.setDeleted(Boolean.TRUE.equals(doc.getBoolean("deleted")));
        note.setCompleted(Boolean.TRUE.equals(doc.getBoolean("completed")));
        note.setDeletedAt(FirestoreHelper.toLocalDateTime(doc.getTimestamp("deletedAt")));
        note.setPurgeAt(FirestoreHelper.toLocalDateTime(doc.getTimestamp("purgeAt")));
        note.setUrgency(doc.getString("urgency") != null ? doc.getString("urgency") : "media");
        note.setUserId(doc.getLong("userId"));
        note.setCreatedAt(FirestoreHelper.toLocalDateTime(doc.getTimestamp("createdAt")));
        note.setUpdatedAt(FirestoreHelper.toLocalDateTime(doc.getTimestamp("updatedAt")));
        return note;
    }

    private Page<Note> toPage(List<Note> items, Pageable pageable) {
        Comparator<Note> comparator = buildComparator(pageable.getSort());
        List<Note> sorted = items.stream().sorted(comparator).toList();
        if (pageable.isUnpaged()) {
            return new PageImpl<>(sorted);
        }
        int start = (int) pageable.getOffset();
        if (start >= sorted.size()) {
            return new PageImpl<>(List.of(), pageable, sorted.size());
        }
        int end = Math.min(start + pageable.getPageSize(), sorted.size());
        return new PageImpl<>(sorted.subList(start, end), pageable, sorted.size());
    }

    private Comparator<Note> buildComparator(Sort sort) {
        if (sort == null || sort.isUnsorted()) {
            return Comparator.comparing(Note::getUpdatedAt, Comparator.nullsLast(Comparator.naturalOrder())).reversed();
        }
        Comparator<Note> combined = null;
        for (Sort.Order order : sort) {
            Comparator<Note> c = switch (order.getProperty()) {
                case "title" -> Comparator.comparing(n -> n.getTitle() == null ? "" : n.getTitle().toLowerCase(Locale.ROOT));
                case "createdAt" -> Comparator.comparing(Note::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()));
                case "updatedAt" -> Comparator.comparing(Note::getUpdatedAt, Comparator.nullsLast(Comparator.naturalOrder()));
                default -> Comparator.comparing(Note::getUpdatedAt, Comparator.nullsLast(Comparator.naturalOrder()));
            };
            if (order.isDescending()) {
                c = c.reversed();
            }
            combined = combined == null ? c : combined.thenComparing(c);
        }
        return combined != null ? combined
                : Comparator.comparing(Note::getUpdatedAt, Comparator.nullsLast(Comparator.naturalOrder())).reversed();
    }
}
