package com.noteservice.service;

import com.noteservice.dto.CategoryRequest;
import com.noteservice.dto.CategoryResponse;
import com.noteservice.exception.BusinessRuleException;
import com.noteservice.exception.CategoryNotFoundException;
import com.noteservice.model.Note;
import com.noteservice.model.NoteCategory;
import com.noteservice.model.NoteType;
import com.noteservice.repository.NoteCategoryRepository;
import com.noteservice.repository.NoteRepository;
import com.noteservice.user.User;
import com.noteservice.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    public CategoryService(NoteCategoryRepository categoryRepository,
                           NoteRepository noteRepository,
                           UserRepository userRepository) {
        this.categoryRepository = categoryRepository;
        this.noteRepository = noteRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public List<CategoryResponse> findAll(Long userId) {
        User user = getUser(userId);
        initializeCatalog(user);
        return categoryRepository.findByUserOrderByNameAsc(user).stream()
                .map(category -> new CategoryResponse(category.getId(), category.getName()))
                .toList();
    }

    @Transactional
    public List<String> findAllNames(Long userId) {
        User user = getUser(userId);
        initializeCatalog(user);
        return categoryRepository.findByUserOrderByNameAsc(user).stream()
                .map(NoteCategory::getName)
                .toList();
    }

    @Transactional
    public CategoryResponse create(CategoryRequest request, Long userId) {
        User user = getUser(userId);
        initializeCatalog(user);
        String name = normalizeName(request == null ? null : request.name());
        if (categoryRepository.existsByUserAndNameIgnoreCase(user, name)) {
            throw new BusinessRuleException("Já existe uma categoria com esse nome.");
        }
        NoteCategory saved = categoryRepository.save(new NoteCategory(name, user));
        return toResponse(saved);
    }

    @Transactional
    public CategoryResponse rename(Long id, CategoryRequest request, Long userId) {
        User user = getUser(userId);
        initializeCatalog(user);
        NoteCategory category = categoryRepository.findByIdAndUser(id, user)
                .orElseThrow(() -> new CategoryNotFoundException(id));
        String newName = normalizeName(request == null ? null : request.name());
        if (categoryRepository.existsByUserAndNameIgnoreCaseAndIdNot(user, newName, id)) {
            throw new BusinessRuleException("Já existe uma categoria com esse nome.");
        }

        String oldName = category.getName();
        for (Note note : noteRepository.findByUser(user)) {
            if (isManagedCategoryNote(note) && sameName(note.getCategory(), oldName)) {
                note.setCategory(newName);
            }
        }

        category.setName(newName);
        return toResponse(categoryRepository.save(category));
    }

    @Transactional
    public void delete(Long id, Long userId) {
        User user = getUser(userId);
        initializeCatalog(user);
        NoteCategory category = categoryRepository.findByIdAndUser(id, user)
                .orElseThrow(() -> new CategoryNotFoundException(id));

        for (Note note : noteRepository.findByUser(user)) {
            if (isManagedCategoryNote(note) && sameName(note.getCategory(), category.getName())) {
                note.setCategory(null);
            }
        }
        categoryRepository.delete(category);
    }

    /** Adds categories arriving through the existing note API to the account catalog. */
    @Transactional
    public void ensureCategory(User user, String rawName) {
        if (user == null || rawName == null || rawName.isBlank()) return;
        initializeCatalog(user);
        String name = normalizeName(rawName);
        if (!categoryRepository.existsByUserAndNameIgnoreCase(user, name)) {
            categoryRepository.save(new NoteCategory(name, user));
        }
    }

    private void initializeCatalog(User user) {
        if (user.isCategoriesInitialized()) return;

        DEFAULT_CATEGORIES.forEach(name -> addIfMissing(user, name));
        noteRepository.findByUser(user).stream()
                .filter(this::isManagedCategoryNote)
                .map(Note::getCategory)
                .filter(name -> name != null && !name.isBlank())
                .map(String::trim)
                .forEach(name -> addIfMissing(user, name));

        user.setCategoriesInitialized(true);
        userRepository.save(user);
    }

    private void addIfMissing(User user, String name) {
        if (!categoryRepository.existsByUserAndNameIgnoreCase(user, name)) {
            categoryRepository.save(new NoteCategory(name, user));
        }
    }

    private User getUser(Long userId) {
        if (userId == null) {
            return userRepository.findByEmailIgnoreCase("dev@notecore.com")
                    .orElseGet(() -> userRepository.save(new User("Dev User", "dev@notecore.com", "dummyhash")));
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
