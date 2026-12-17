package com.noteservice.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class NoteRevision {

    private Long id;
    private Long noteId;
    private Long userId;
    private NoteType noteType;
    private String title;
    private String category;
    private String author;
    private Set<String> tags = new LinkedHashSet<>();
    private String content;
    private List<ChecklistItem> items;
    private String urgency;
    private boolean favorite;
    private boolean deleted;
    private boolean completed;
    private LocalDateTime savedAt;

    public NoteRevision() {}

    public static NoteRevision fromNote(Note note) {
        NoteRevision rev = new NoteRevision();
        rev.setNoteId(note.getId());
        rev.setUserId(note.getUserId());
        rev.setNoteType(note.getType());
        rev.setTitle(note.getTitle());
        rev.setCategory(note.getCategory());
        rev.setAuthor(note.getAuthor());
        rev.setTags(note.getTags() != null ? new LinkedHashSet<>(note.getTags()) : new LinkedHashSet<>());
        rev.setUrgency(note.getUrgency());
        rev.setFavorite(note.isFavorite());
        rev.setDeleted(note.isDeleted());
        rev.setCompleted(note.isCompleted());
        rev.setSavedAt(LocalDateTime.now());

        if (note instanceof TextNote textNote) {
            rev.setContent(textNote.getContent());
        } else if (note instanceof MarkdownNote markdownNote) {
            rev.setContent(markdownNote.getMarkdown());
        } else if (note instanceof CodeNote codeNote) {
            rev.setContent(codeNote.getCode());
        } else if (note instanceof ChecklistNote checklistNote) {
            List<ChecklistItem> copiedItems = new ArrayList<>();
            if (checklistNote.getItems() != null) {
                for (ChecklistItem item : checklistNote.getItems()) {
                    copiedItems.add(new ChecklistItem(item.getText(), item.isDone()));
                }
            }
            rev.setItems(copiedItems);
        }
        return rev;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getNoteId() { return noteId; }
    public void setNoteId(Long noteId) { this.noteId = noteId; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public NoteType getNoteType() { return noteType; }
    public void setNoteType(NoteType noteType) { this.noteType = noteType; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getAuthor() { return author; }
    public void setAuthor(String author) { this.author = author; }
    public Set<String> getTags() { return tags; }
    public void setTags(Set<String> tags) { this.tags = tags != null ? new LinkedHashSet<>(tags) : new LinkedHashSet<>(); }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public List<ChecklistItem> getItems() { return items; }
    public void setItems(List<ChecklistItem> items) { this.items = items; }
    public String getUrgency() { return urgency; }
    public void setUrgency(String urgency) { this.urgency = urgency; }
    public boolean isFavorite() { return favorite; }
    public void setFavorite(boolean favorite) { this.favorite = favorite; }
    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }
    public boolean isCompleted() { return completed; }
    public void setCompleted(boolean completed) { this.completed = completed; }
    public LocalDateTime getSavedAt() { return savedAt; }
    public void setSavedAt(LocalDateTime savedAt) { this.savedAt = savedAt; }
}
