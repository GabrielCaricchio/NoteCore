package com.noteservice.service;

import com.noteservice.dto.CategoryRequest;
import com.noteservice.dto.CategoryResponse;
import com.noteservice.exception.BusinessRuleException;
import com.noteservice.exception.CategoryNotFoundException;
import com.noteservice.model.AuditLog;
import com.noteservice.model.Note;
import com.noteservice.model.NoteCategory;
import com.noteservice.model.NoteType;
import com.noteservice.repository.AuditLogRepository;
import com.noteservice.repository.NoteCategoryRepository;
import com.noteservice.repository.NoteRepository;
import com.noteservice.user.User;
import com.noteservice.user.UserRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

@Service
public class CategoryService {

    private static final List<String> DEFAULT_CATEGORIES = List.of(
            "Financeiro", "Operações", "Recursos Humanos", "Comercial", "Jurídico", "Tecnologia", "Estratégia"
    );

    private final NoteCategoryRepository categoryRepository;
    private final NoteRepository noteRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;

    public CategoryService(NoteCategoryRepository categoryRepository,
                           NoteRepository noteRepository,
                           UserRepository userRepository,
                           AuditLogRepository auditLogRepository) {
        this.categoryRepository = categoryRepository;
        this.noteRepository = noteRepository;
        this.userRepository = userRepository;
        this.auditLogRepository = auditLogRepository;
    }

    public List<CategoryResponse> findAll(Long userId) {
        User user = getUser(userId);
        initializeCatalog(user);
        return categoryRepository.findByUserIdOrderByNameAsc(user.getId()).stream()
                .map(category -> new CategoryResponse(category.getId(), category.getName()))
                .toList();
    }

    public List<String> findAllNames(Long userId) {
        User user = getUser(userId);
        initializeCatalog(user);
        return categoryRepository.findByUserIdOrderByNameAsc(user.getId()).stream()
                .map(NoteCategory::getName)
                .toList();
    }

    public CategoryResponse create(CategoryRequest request, Long userId) {
        User user = getUser(userId);
        initializeCatalog(user);
        String name = normalizeName(request == null ? null : request.name());
        if (categoryRepository.existsByUserIdAndNameIgnoreCase(user.getId(), name)) {
            throw new BusinessRuleException("Já existe uma categoria com esse nome.");
        }
        NoteCategory saved = categoryRepository.save(new NoteCategory(name, user));
        auditLogRepository.save(new AuditLog(
                user.getId(), "CATEGORY_CREATE", "CATEGORY", saved.getId(), "name=" + saved.getName()));
        return toResponse(saved);
    }

    public CategoryResponse rename(Long id, CategoryRequest request, Long userId) {
        User user = getUser(userId);
        initializeCatalog(user);
        NoteCategory category = categoryRepository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new CategoryNotFoundException(id));
        String newName = normalizeName(request == null ? null : request.name());
        if (categoryRepository.existsByUserIdAndNameIgnoreCaseAndIdNot(user.getId(), newName, id)) {
            throw new BusinessRuleException("Já existe uma categoria com esse nome.");
        }

        String oldName = category.getName();
        for (Note note : noteRepository.findByUserId(user.getId())) {
            if (isManagedCategoryNote(note) && sameName(note.getCategory(), oldName)) {
                note.setCategory(newName);
                noteRepository.save(note);
            }
        }

        category.setName(newName);
        NoteCategory saved = categoryRepository.save(category);
        auditLogRepository.save(new AuditLog(
                user.getId(), "CATEGORY_RENAME", "CATEGORY", saved.getId(), oldName + " -> " + newName));
        return toResponse(saved);
    }

    public void delete(Long id, Long userId) {
        User user = getUser(userId);
        initializeCatalog(user);
        NoteCategory category = categoryRepository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new CategoryNotFoundException(id));

        for (Note note : noteRepository.findByUserId(user.getId())) {
            if (isManagedCategoryNote(note) && sameName(note.getCategory(), category.getName())) {
                note.setCategory(null);
                noteRepository.save(note);
            }
        }
        categoryRepository.delete(category);
        auditLogRepository.save(new AuditLog(
                user.getId(), "CATEGORY_DELETE", "CATEGORY", id, "name=" + category.getName()));
    }

    /** Adds categories arriving through the existing note API to the account catalog. */
    public void ensureCategory(User user, String rawName) {
        if (user == null || user.getId() == null || rawName == null || rawName.isBlank()) {
            return;
        }
        initializeCatalog(user);
        String name = normalizeName(rawName);
        if (!categoryRepository.existsByUserIdAndNameIgnoreCase(user.getId(), name)) {
            categoryRepository.save(new NoteCategory(name, user));
        }
    }

    private void initializeCatalog(User user) {
        if (user.isCategoriesInitialized()) {
            return;
        }

        DEFAULT_CATEGORIES.forEach(name -> addIfMissing(user, name));
        noteRepository.findByUserId(user.getId()).stream()
                .filter(this::isManagedCategoryNote)
                .map(Note::getCategory)
                .filter(name -> name != null && !name.isBlank())
                .map(String::trim)
                .forEach(name -> addIfMissing(user, name));

        user.setCategoriesInitialized(true);
        userRepository.save(user);
    }

    private void addIfMissing(User user, String name) {
        if (!categoryRepository.existsByUserIdAndNameIgnoreCase(user.getId(), name)) {
            categoryRepository.save(new NoteCategory(name, user));
        }
    }

    private User getUser(Long userId) {
        if (userId == null || userId <= 0) {
            throw new AccessDeniedException("Usuário autenticado é obrigatório.");
        }
        return userRepository.findById(userId)
                .orElseThrow(() -> new BusinessRuleException("Usuário não encontrado."));
    }

    private String normalizeName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            throw new BusinessRuleException("O nome da categoria é obrigatório.");
        }
        String name = rawName.trim();
        if (name.length() > 50) {
            throw new BusinessRuleException("A categoria deve ter no máximo 50 caracteres.");
        }
        return name;
    }

    private boolean isManagedCategoryNote(Note note) {
        return note.getType() != NoteType.CODE;
    }

    private boolean sameName(String left, String right) {
        return left != null && right != null
                && left.trim().toLowerCase(Locale.ROOT).equals(right.trim().toLowerCase(Locale.ROOT));
    }

    private CategoryResponse toResponse(NoteCategory category) {
        return new CategoryResponse(category.getId(), category.getName());
    }
}
