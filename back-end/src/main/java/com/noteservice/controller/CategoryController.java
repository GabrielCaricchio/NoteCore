package com.noteservice.controller;

import com.noteservice.dto.CategoryRequest;
import com.noteservice.dto.CategoryResponse;
import com.noteservice.service.CategoryService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {

    private final CategoryService service;

    public CategoryController(CategoryService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<List<CategoryResponse>> findAll(Authentication auth) {
        return ResponseEntity.ok(service.findAll(userId(auth)));
    }

    @PostMapping
    public ResponseEntity<CategoryResponse> create(@Valid @RequestBody CategoryRequest request, Authentication auth) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request, userId(auth)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<CategoryResponse> rename(@PathVariable Long id,
                                                   @Valid @RequestBody CategoryRequest request,
                                                   Authentication auth) {
        return ResponseEntity.ok(service.rename(id, request, userId(auth)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id, Authentication auth) {
        service.delete(id, userId(auth));
        return ResponseEntity.noContent().build();
    }

    private Long userId(Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || auth.getPrincipal() == null) {
            throw new AuthenticationCredentialsNotFoundException("Autenticação obrigatória.");
        }
        if (auth.getPrincipal() instanceof Number number) {
            long id = number.longValue();
            if (id > 0) {
                return id;
            }
        }
        throw new AuthenticationCredentialsNotFoundException("Principal de autenticação inválido.");
    }
}
