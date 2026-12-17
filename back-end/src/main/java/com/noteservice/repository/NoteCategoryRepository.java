package com.noteservice.repository;

import com.noteservice.model.NoteCategory;

import java.util.List;
import java.util.Optional;

public interface NoteCategoryRepository {
    NoteCategory save(NoteCategory category);
    List<NoteCategory> findByUserIdOrderByNameAsc(Long userId);
    Optional<NoteCategory> findByIdAndUserId(Long id, Long userId);
    Optional<NoteCategory> findByUserIdAndNameIgnoreCase(Long userId, String name);
    boolean existsByUserIdAndNameIgnoreCase(Long userId, String name);
    boolean existsByUserIdAndNameIgnoreCaseAndIdNot(Long userId, String name, Long id);
    void delete(NoteCategory category);
}
