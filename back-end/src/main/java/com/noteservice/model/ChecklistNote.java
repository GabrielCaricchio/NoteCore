package com.noteservice.model;

import java.util.ArrayList;
import java.util.List;

public class ChecklistNote extends Note {

    private List<ChecklistItem> items = new ArrayList<>();

    @Override
    public NoteType getType() {
        return NoteType.CHECKLIST;
    }

    public List<ChecklistItem> getItems() {
        return items;
    }

    public void setItems(List<ChecklistItem> items) {
        this.items = items != null ? new ArrayList<>(items) : new ArrayList<>();
    }

    public void replaceItems(List<ChecklistItem> newItems) {
        this.items.clear();
        if (newItems != null) {
            this.items.addAll(newItems);
        }
    }
}
