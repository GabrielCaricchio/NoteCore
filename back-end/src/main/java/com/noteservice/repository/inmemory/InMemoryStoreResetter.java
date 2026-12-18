package com.noteservice.repository.inmemory;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile({"test", "demo"})
public class InMemoryStoreResetter {

    private final InMemoryCounterRepository counterRepository;
    private final InMemoryUserRepository userRepository;
    private final InMemoryNoteRepository noteRepository;
    private final InMemoryTaskRepository taskRepository;
    private final InMemoryNoteCategoryRepository categoryRepository;
    private final InMemoryAuditLogRepository auditLogRepository;
    private final InMemoryNoteRevisionRepository noteRevisionRepository;

    public InMemoryStoreResetter(
            InMemoryCounterRepository counterRepository,
            InMemoryUserRepository userRepository,
            InMemoryNoteRepository noteRepository,
            InMemoryTaskRepository taskRepository,
            InMemoryNoteCategoryRepository categoryRepository,
            InMemoryAuditLogRepository auditLogRepository,
            InMemoryNoteRevisionRepository noteRevisionRepository) {
        this.counterRepository = counterRepository;
        this.userRepository = userRepository;
        this.noteRepository = noteRepository;
        this.taskRepository = taskRepository;
        this.categoryRepository = categoryRepository;
        this.auditLogRepository = auditLogRepository;
        this.noteRevisionRepository = noteRevisionRepository;
    }

    public void clearAll() {
        counterRepository.clear();
        userRepository.clear();
        noteRepository.clear();
        taskRepository.clear();
        categoryRepository.clear();
        auditLogRepository.clear();
        noteRevisionRepository.clear();
    }
}
