package com.noteservice.repository.inmemory;

import com.noteservice.model.NoteRevision;
import com.noteservice.repository.NoteRevisionRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

@Repository
@Profile({"test", "demo"})
public class InMemoryNoteRevisionRepository implements NoteRevisionRepository {

    private final ConcurrentHashMap<Long, NoteRevision> store = new ConcurrentHashMap<>();
    private final InMemoryCounterRepository counterRepository;

    public InMemoryNoteRevisionRepository(InMemoryCounterRepository counterRepository) {
        this.counterRepository = counterRepository;
    }

    @Override
    public NoteRevision save(NoteRevision revision) {
        if (revision.getId() == null) {
            revision.setId(counterRepository.nextId("note_revisions"));
        }
        if (revision.getSavedAt() == null) {
            revision.setSavedAt(LocalDateTime.now());
        }
        store.put(revision.getId(), revision);
        return revision;
    }

    @Override
    public List<NoteRevision> findByNoteIdAndUserIdOrderBySavedAtDesc(Long noteId, Long userId) {
        if (noteId == null || userId == null) {
            return List.of();
        }
        return store.values().stream()
                .filter(r -> noteId.equals(r.getNoteId()) && userId.equals(r.getUserId()))
                .sorted(Comparator.comparing(NoteRevision::getSavedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(NoteRevision::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    public void clear() {
        store.clear();
    }
}
