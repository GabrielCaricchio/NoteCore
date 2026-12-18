package com.noteservice.repository.inmemory;

import com.noteservice.model.NoteCategory;
import com.noteservice.repository.NoteCategoryRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Repository
@Profile({"test", "demo"})
public class InMemoryNoteCategoryRepository implements NoteCategoryRepository {

    private final ConcurrentHashMap<Long, NoteCategory> store = new ConcurrentHashMap<>();
    private final InMemoryCounterRepository counterRepository;

    public InMemoryNoteCategoryRepository(InMemoryCounterRepository counterRepository) {
        this.counterRepository = counterRepository;
    }

    @Override
    public NoteCategory save(NoteCategory category) {
        LocalDateTime now = LocalDateTime.now();
        if (category.getId() == null) {
            category.setId(counterRepository.nextId("note_categories"));
            if (category.getCreatedAt() == null) {
                category.setCreatedAt(now);
            }
        }
        category.setUpdatedAt(now);
        store.put(category.getId(), category);
        return category;
    }

    @Override
    public List<NoteCategory> findByUserIdOrderByNameAsc(Long userId) {
        if (userId == null) {
            return List.of();
        }
        return store.values().stream()
                .filter(c -> userId.equals(c.getUserId()))
                .sorted(Comparator.comparing(c -> c.getName() == null ? "" : c.getName(), String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Override
    public Optional<NoteCategory> findByIdAndUserId(Long id, Long userId) {
        if (id == null || userId == null) {
            return Optional.empty();
        }
        NoteCategory category = store.get(id);
        if (category != null && userId.equals(category.getUserId())) {
            return Optional.of(category);
        }
        return Optional.empty();
    }

    @Override
    public Optional<NoteCategory> findByUserIdAndNameIgnoreCase(Long userId, String name) {
        if (userId == null || name == null) {
            return Optional.empty();
        }
        String norm = name.trim().toLowerCase(Locale.ROOT);
        return store.values().stream()
                .filter(c -> userId.equals(c.getUserId())
                        && c.getName() != null
                        && c.getName().trim().toLowerCase(Locale.ROOT).equals(norm))
                .findFirst();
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
        String norm = name.trim().toLowerCase(Locale.ROOT);
        return store.values().stream()
                .anyMatch(c -> userId.equals(c.getUserId())
                        && !c.getId().equals(id)
                        && c.getName() != null
                        && c.getName().trim().toLowerCase(Locale.ROOT).equals(norm));
    }

    @Override
    public void delete(NoteCategory category) {
        if (category != null && category.getId() != null) {
            store.remove(category.getId());
        }
    }

    public void clear() {
        store.clear();
    }
}
