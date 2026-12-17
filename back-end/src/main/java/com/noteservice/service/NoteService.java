package com.noteservice.service;

import com.noteservice.dto.NoteRequest;
import com.noteservice.dto.NoteResponse;
import com.noteservice.exception.BusinessRuleException;
import com.noteservice.exception.NoteNotFoundException;
import com.noteservice.model.AuditLog;
import com.noteservice.model.Note;
import com.noteservice.model.NoteRevision;
import com.noteservice.model.NoteType;
import com.noteservice.repository.AuditLogRepository;
import com.noteservice.repository.NoteRepository;
import com.noteservice.repository.NoteRevisionRepository;
import com.noteservice.strategy.NoteHandlerRegistry;
import com.noteservice.strategy.NoteTypeHandler;
import com.noteservice.user.User;
import com.noteservice.user.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class NoteService {

    private final NoteRepository repository;
    private final NoteHandlerRegistry registry;
    private final UserRepository userRepository;
    private final CategoryService categoryService;
    private final AuditLogRepository auditLogRepository;
    private final NoteRevisionRepository noteRevisionRepository;
    private final int retentionDays;

    public NoteService(NoteRepository repository,
                       NoteHandlerRegistry registry,
                       UserRepository userRepository,
                       CategoryService categoryService,
                       AuditLogRepository auditLogRepository,
                       NoteRevisionRepository noteRevisionRepository,
                       @Value("${notecore.trash.retention-days:30}") int retentionDays) {
        this.repository = repository;
        this.registry = registry;
        this.userRepository = userRepository;
        this.categoryService = categoryService;
        this.auditLogRepository = auditLogRepository;
        this.noteRevisionRepository = noteRevisionRepository;
        this.retentionDays = retentionDays;
    }

    private User getUser(Long userId) {
        if (userId == null || userId <= 0) {
            throw new AccessDeniedException("Usuário autenticado é obrigatório.");
        }
        return userRepository.findById(userId)
                .orElseThrow(() -> new BusinessRuleException("Usuário não encontrado."));
    }

    private Note findNoteScoped(Long id, Long userId) {
        User user = getUser(userId);
        return repository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new NoteNotFoundException(id));
    }

    public NoteResponse create(NoteRequest request, Long userId) {
        User user = getUser(userId);
        NoteTypeHandler handler = registry.get(request.type());
        handler.validate(request);

        String title = request.title().trim();
        if (repository.existsByTitleIgnoreCaseAndUserId(title, user.getId())) {
            throw new BusinessRuleException("Já existe uma nota com o título '" + title + "'");
        }

        Note note = handler.create(request);
        note.setTitle(title);
        note.setCategory(request.category() != null ? request.category().trim() : null);
        if (note.getType() != NoteType.CODE) {
            categoryService.ensureCategory(user, note.getCategory());
        }
        String author = (request.author() != null && !request.author().isBlank())
                ? request.author().trim()
                : user.getName();
        note.setAuthor(author);
        note.setUrgency(request.urgency() != null ? request.urgency() : "media");
        note.setFavorite(Boolean.TRUE.equals(request.favorite()));
        applyDeletedState(note, Boolean.TRUE.equals(request.deleted()));
        note.setCompleted(Boolean.TRUE.equals(request.completed()));
        note.setUser(user);

        if (request.tags() != null) {
            note.setTags(sanitizeTags(request.tags()));
        }

        Note saved = repository.save(note);
        auditLogRepository.save(new AuditLog(
                user.getId(), "NOTE_CREATE", "NOTE", saved.getId(),
                "type=" + saved.getType() + "; title=" + saved.getTitle()));
        return handler.toResponse(saved);
    }

    public List<NoteResponse> findAll(Long userId) {
        User user = getUser(userId);
        return repository.findByUserId(user.getId()).stream().map(this::toResponse).toList();
    }

    public NoteResponse findById(Long id, Long userId) {
        return toResponse(findNoteScoped(id, userId));
    }

    public Page<NoteResponse> findAll(Pageable pageable, Long userId) {
        User user = getUser(userId);
        return repository.findByUserIdAndDeletedFalse(user.getId(), pageable).map(this::toResponse);
    }

    public Page<NoteResponse> search(String query, Pageable pageable, Long userId) {
        User user = getUser(userId);
        return repository.searchByUser(user.getId(), query, pageable).map(this::toResponse);
    }

    public Page<NoteResponse> filter(NoteType type, String category, String author, String tag, Pageable pageable, Long userId) {
        User user = getUser(userId);
        return repository.filterByUser(user.getId(), type, category, author, tag, pageable).map(this::toResponse);
    }

    public NoteResponse update(Long id, NoteRequest request, Long userId) {
        User user = getUser(userId);
        Note note = repository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new NoteNotFoundException(id));

        if (note.getType() != request.type()) {
            throw new BusinessRuleException("O tipo da nota não pode ser alterado (" + note.getType() + ")");
        }

        NoteTypeHandler handler = registry.get(note.getType());
        handler.validate(request);

        String title = request.title().trim();
        if (repository.existsByTitleIgnoreCaseAndIdNotAndUserId(title, id, user.getId())) {
            throw new BusinessRuleException("Já existe uma nota com o título '" + title + "'");
        }

        // Snapshot automático antes de mutar e sobrescrever a nota
        noteRevisionRepository.save(NoteRevision.fromNote(note));

        handler.update(note, request);
        note.setTitle(title);
        note.setCategory(request.category() != null ? request.category().trim() : null);
        if (note.getType() != NoteType.CODE) {
            categoryService.ensureCategory(user, note.getCategory());
        }
        String author = (request.author() != null && !request.author().isBlank())
                ? request.author().trim()
                : (note.getAuthor() != null ? note.getAuthor() : user.getName());
        note.setAuthor(author);

        if (request.urgency() != null) note.setUrgency(request.urgency());
        if (request.favorite() != null) note.setFavorite(request.favorite());
        if (request.deleted() != null) applyDeletedState(note, request.deleted());
        if (request.completed() != null) note.setCompleted(request.completed());

        if (request.tags() != null) {
            note.setTags(sanitizeTags(request.tags()));
        }

        Note saved = repository.save(note);
        auditLogRepository.save(new AuditLog(
                user.getId(), "NOTE_UPDATE", "NOTE", saved.getId(),
                "type=" + saved.getType() + "; title=" + saved.getTitle()));
        return handler.toResponse(saved);
    }

    public NoteResponse addTags(Long id, Collection<String> tags, Long userId) {
        Note note = findNoteScoped(id, userId);
        if (tags != null) {
            tags.forEach(note::addTag);
        }
        return toResponse(repository.save(note));
    }

    public NoteResponse removeTag(Long id, String tag, Long userId) {
        Note note = findNoteScoped(id, userId);
        note.removeTag(tag);
        return toResponse(repository.save(note));
    }

    public List<String> findAllTags(Long userId) {
        User user = getUser(userId);
        return repository.findAllDistinctTagsByUserId(user.getId());
    }

    public List<String> findAllCategories(Long userId) {
        User user = getUser(userId);
        return repository.findAllDistinctCategoriesByUserId(user.getId());
    }

    public void delete(Long id, Long userId) {
        Note note = findNoteScoped(id, userId);
        repository.delete(note);
        auditLogRepository.save(new AuditLog(
                note.getUserId(), "NOTE_DELETE", "NOTE", id, "deleted_permanently"));
    }

    private void applyDeletedState(Note note, boolean deleted) {
        if (deleted) {
            if (!note.isDeleted() || note.getDeletedAt() == null) {
                LocalDateTime now = LocalDateTime.now();
                note.setDeleted(true);
                note.setDeletedAt(now);
                note.setPurgeAt(now.plusDays(retentionDays));
            } else if (note.getPurgeAt() == null) {
                note.setPurgeAt(note.getDeletedAt().plusDays(retentionDays));
            }
        } else {
            note.setDeleted(false);
            note.setDeletedAt(null);
            note.setPurgeAt(null);
        }
    }

    private NoteResponse toResponse(Note note) {
        return registry.get(note.getType()).toResponse(note);
    }

    private Set<String> sanitizeTags(Collection<String> rawTags) {
        Set<String> clean = new LinkedHashSet<>();
        for (String tag : rawTags) {
            if (tag != null && !tag.isBlank()) {
                clean.add(tag.trim().toLowerCase());
            }
        }
        return clean;
    }
}
