package com.noteservice.repository;

import com.noteservice.model.NoteCategory;
import com.noteservice.user.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface NoteCategoryRepository extends JpaRepository<NoteCategory, Long> {
    List<NoteCategory> findByUserOrderByNameAsc(User user);
    Optional<NoteCategory> findByIdAndUser(Long id, User user);
    Optional<NoteCategory> findByUserAndNameIgnoreCase(User user, String name);
    boolean existsByUserAndNameIgnoreCase(User user, String name);
    boolean existsByUserAndNameIgnoreCaseAndIdNot(User user, String name, Long id);
}
