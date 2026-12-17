package com.noteservice.repository;

import com.noteservice.model.Note;
import com.noteservice.model.NoteType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface NoteRepository {
    Note save(Note note);
    Optional<Note> findById(Long id);
    Optional<Note> findByIdAndUserId(Long id, Long userId);
    List<Note> findByUserId(Long userId);
    List<Note> findByUserIdAndDeletedFalse(Long userId);
    Page<Note> findByUserIdAndDeletedFalse(Long userId, Pageable pageable);
    List<Note> findByUserIdAndDeletedTrue(Long userId);
    boolean existsByTitleIgnoreCaseAndUserId(String title, Long userId);
    boolean existsByTitleIgnoreCaseAndIdNotAndUserId(String title, Long id, Long userId);
    Page<Note> searchByUser(Long userId, String query, Pageable pageable);
    Page<Note> filterByUser(Long userId, NoteType type, String category, String author, String tag, Pageable pageable);
    List<String> findAllDistinctTagsByUserId(Long userId);
    List<String> findAllDistinctCategoriesByUserId(Long userId);
    List<Note> findExpiredTrash(Instant now);
    List<Note> findDeletedWithoutDeletedAt();
    void delete(Note note);
    void deleteAll(Collection<Note> notes);
}
