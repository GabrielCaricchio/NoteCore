package com.noteservice.repository.inmemory;

import com.noteservice.model.Note;
import com.noteservice.model.NoteType;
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
import java.time.ZoneId;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Repository
@Profile({"test", "demo"})
public class InMemoryNoteRepository implements NoteRepository {

    private final ConcurrentHashMap<Long, Note> store = new ConcurrentHashMap<>();
    private final InMemoryCounterRepository counterRepository;

    @Value("${notecore.trash.retention-days:30}")
    private int retentionDays = 30;

    public InMemoryNoteRepository(InMemoryCounterRepository counterRepository) {
        this.counterRepository = counterRepository;
    }

    @Override
    public Note save(Note note) {
        LocalDateTime now = LocalDateTime.now();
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
        store.put(note.getId(), note);
        return note;
    }

    @Override
    public Optional<Note> findById(Long id) {
        return id == null ? Optional.empty() : Optional.ofNullable(store.get(id));
    }

    @Override
    public Optional<Note> findByIdAndUserId(Long id, Long userId) {
        if (id == null || userId == null) {
            return Optional.empty();
        }
        Note note = store.get(id);
        if (note != null && userId.equals(note.getUserId())) {
            return Optional.of(note);
        }
        return Optional.empty();
    }

    @Override
    public List<Note> findByUserId(Long userId) {
        if (userId == null) {
            return List.of();
        }
        return store.values().stream()
                .filter(n -> userId.equals(n.getUserId()))
                .toList();
    }

    @Override
    public List<Note> findByUserIdAndDeletedFalse(Long userId) {
        if (userId == null) {
            return List.of();
        }
        return store.values().stream()
                .filter(n -> userId.equals(n.getUserId()) && !n.isDeleted())
                .toList();
    }

    @Override
    public Page<Note> findByUserIdAndDeletedFalse(Long userId, Pageable pageable) {
        List<Note> filtered = findByUserIdAndDeletedFalse(userId);
        return toPage(filtered, pageable);
    }

    @Override
    public List<Note> findByUserIdAndDeletedTrue(Long userId) {
        if (userId == null) {
            return List.of();
        }
        return store.values().stream()
                .filter(n -> userId.equals(n.getUserId()) && n.isDeleted())
                .toList();
    }

    @Override
    public boolean existsByTitleIgnoreCaseAndUserId(String title, Long userId) {
        if (title == null || userId == null) {
            return false;
        }
        String norm = title.trim().toLowerCase(Locale.ROOT);
        return store.values().stream()
                .anyMatch(n -> userId.equals(n.getUserId())
                        && n.getTitle() != null
                        && n.getTitle().trim().toLowerCase(Locale.ROOT).equals(norm));
    }

    @Override
    public boolean existsByTitleIgnoreCaseAndIdNotAndUserId(String title, Long id, Long userId) {
        if (title == null || userId == null) {
            return false;
        }
        String norm = title.trim().toLowerCase(Locale.ROOT);
        return store.values().stream()
                .anyMatch(n -> userId.equals(n.getUserId())
                        && !n.getId().equals(id)
                        && n.getTitle() != null
                        && n.getTitle().trim().toLowerCase(Locale.ROOT).equals(norm));
    }

    @Override
    public Page<Note> searchByUser(Long userId, String query, Pageable pageable) {
        if (userId == null) {
            return Page.empty(pageable);
        }
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Note> matches = store.values().stream()
                .filter(n -> userId.equals(n.getUserId()) && !n.isDeleted())
                .filter(n -> q.isEmpty() || matchesQuery(n, q))
                .toList();
        return toPage(matches, pageable);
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
        List<Note> matches = store.values().stream()
                .filter(n -> userId.equals(n.getUserId()) && !n.isDeleted())
                .filter(n -> type == null || n.getType() == type)
                .filter(n -> category == null || category.isBlank()
                        || (n.getCategory() != null && n.getCategory().equalsIgnoreCase(category.trim())))
                .filter(n -> author == null || author.isBlank()
                        || (n.getAuthor() != null && n.getAuthor().toLowerCase(Locale.ROOT).contains(author.trim().toLowerCase(Locale.ROOT))))
                .filter(n -> tag == null || tag.isBlank()
                        || (n.getTags() != null && n.getTags().stream().anyMatch(t -> t.equalsIgnoreCase(tag.trim()))))
                .toList();
        return toPage(matches, pageable);
    }

    @Override
    public List<String> findAllDistinctTagsByUserId(Long userId) {
        if (userId == null) {
            return List.of();
        }
        return store.values().stream()
                .filter(n -> userId.equals(n.getUserId()) && !n.isDeleted())
                .flatMap(n -> n.getTags().stream())
                .distinct()
                .sorted()
                .toList();
    }

    @Override
    public List<String> findAllDistinctCategoriesByUserId(Long userId) {
        if (userId == null) {
            return List.of();
        }
        return store.values().stream()
                .filter(n -> userId.equals(n.getUserId()) && !n.isDeleted() && n.getCategory() != null)
                .map(Note::getCategory)
                .distinct()
                .sorted()
                .toList();
    }

    @Override
    public List<Note> findExpiredTrash(Instant now) {
        LocalDateTime cutoff = LocalDateTime.ofInstant(now, ZoneId.systemDefault());
        LocalDateTime legacyLimit = cutoff.minusDays(retentionDays);
        return store.values().stream()
                .filter(Note::isDeleted)
                .filter(n -> (n.getPurgeAt() != null && !n.getPurgeAt().isAfter(cutoff))
                        || (n.getPurgeAt() == null && n.getDeletedAt() != null && n.getDeletedAt().isBefore(legacyLimit)))
                .toList();
    }

    @Override
    public List<Note> findDeletedWithoutDeletedAt() {
        return store.values().stream()
                .filter(n -> n.isDeleted() && n.getDeletedAt() == null)
                .toList();
    }

    @Override
    public void delete(Note note) {
        if (note != null && note.getId() != null) {
            store.remove(note.getId());
        }
    }

    @Override
    public void deleteAll(Collection<Note> notes) {
        if (notes != null) {
            notes.forEach(this::delete);
        }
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

    public void clear() {
        store.clear();
    }
}
