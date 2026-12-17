package com.noteservice.model;

import com.noteservice.user.User;

import java.time.LocalDateTime;

public class NoteCategory {

    private Long id;
    private String name;
    private User user;
    private Long userId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public NoteCategory() {}

    public NoteCategory(String name, User user) {
        this.name = name;
        setUser(user);
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public User getUser() { return user; }
    public void setUser(User user) {
        this.user = user;
        this.userId = user != null ? user.getId() : null;
    }
    public Long getUserId() {
        if (userId != null) {
            return userId;
        }
        return user != null ? user.getId() : null;
    }
    public void setUserId(Long userId) { this.userId = userId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
