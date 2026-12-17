package com.noteservice.controller;

import com.noteservice.dto.NoteRequest;
import com.noteservice.dto.NoteResponse;
import com.noteservice.dto.TagRequest;
import com.noteservice.model.NoteType;
import com.noteservice.service.CategoryService;
import com.noteservice.service.NoteService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/notes")
public class NoteController {

    private final NoteService service;
    private final CategoryService categoryService;

    public NoteController(NoteService service, CategoryService categoryService) {
        this.service = service;
        this.categoryService = categoryService;
    }

    private Long userId(Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || auth.getPrincipal() == null) {
            throw new AuthenticationCredentialsNotFoundException("Autenticação obrigatória.");
        }
        if (auth.getPrincipal() instanceof Number n) {
            long id = n.longValue();
            if (id > 0) {
                return id;
            }
        }
        throw new AuthenticationCredentialsNotFoundException("Principal de autenticação inválido.");
    }

    @PostMapping
    public ResponseEntity<NoteResponse> create(@Valid @RequestBody NoteRequest request, Authentication auth) {
        NoteResponse created = service.create(request, userId(auth));
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping("/{id}")
    public ResponseEntity<NoteResponse> findById(@PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(service.findById(id, userId(auth)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<NoteResponse> update(@PathVariable Long id, @Valid @RequestBody NoteRequest request, Authentication auth) {
        return ResponseEntity.ok(service.update(id, request, userId(auth)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id, Authentication auth) {
        service.delete(id, userId(auth));
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    public ResponseEntity<Page<NoteResponse>> findAll(
            @PageableDefault(page = 0, size = 50, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
            Authentication auth) {
        return ResponseEntity.ok(service.findAll(pageable, userId(auth)));
    }

    @GetMapping("/all")
    public ResponseEntity<List<NoteResponse>> findAll(Authentication auth) {
        return ResponseEntity.ok(service.findAll(userId(auth)));
    }

    @GetMapping("/search")
    public ResponseEntity<Page<NoteResponse>> search(
            @RequestParam String q,
            @PageableDefault(size = 20, sort = "updatedAt", direction = Sort.Direction.DESC) Pageable pageable,
            Authentication auth) {
        return ResponseEntity.ok(service.search(q, pageable, userId(auth)));
    }

    @GetMapping("/filter")
    public ResponseEntity<Page<NoteResponse>> filter(
            @RequestParam(required = false) NoteType type,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String author,
            @RequestParam(required = false) String tag,
            @PageableDefault(size = 20, sort = "updatedAt", direction = Sort.Direction.DESC) Pageable pageable,
            Authentication auth) {
        return ResponseEntity.ok(service.filter(type, category, author, tag, pageable, userId(auth)));
    }

    @GetMapping("/tags")
    public ResponseEntity<List<String>> findAllTags(Authentication auth) {
        return ResponseEntity.ok(service.findAllTags(userId(auth)));
    }

    @GetMapping("/categories")
    public ResponseEntity<List<String>> findAllCategories(Authentication auth) {
        return ResponseEntity.ok(categoryService.findAllNames(userId(auth)));
    }

    @PostMapping("/{id}/tags")
    public ResponseEntity<NoteResponse> addTags(@PathVariable Long id, @Valid @RequestBody TagRequest req, Authentication auth) {
        return ResponseEntity.ok(service.addTags(id, req.tags(), userId(auth)));
    }

    @DeleteMapping("/{id}/tags/{tag}")
    public ResponseEntity<NoteResponse> removeTag(@PathVariable Long id, @PathVariable String tag, Authentication auth) {
        return ResponseEntity.ok(service.removeTag(id, tag, userId(auth)));
    }
}
