package com.noteservice.task;

import com.noteservice.user.User;

import java.time.LocalDateTime;

public class Task {

    private Long id;
    private String title;
    private Long relatedNoteId;
    private String date;
    private String status = "pendente";
    private User user;
    private Long userId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Task() {}

    public Task(String title, Long relatedNoteId, String date, String status, User user) {
        this.title = title;
        this.relatedNoteId = relatedNoteId;
        this.date = date;
        this.status = status != null ? status : "pendente";
        setUser(user);
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public Long getRelatedNoteId() { return relatedNoteId; }
    public void setRelatedNoteId(Long relatedNoteId) { this.relatedNoteId = relatedNoteId; }
    public String getDate() { return date; }
    public void setDate(String date) { this.date = date; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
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
