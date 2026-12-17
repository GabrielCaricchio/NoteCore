package com.noteservice.model;

public class TextNote extends Note {

    private String content;

    @Override
    public NoteType getType() {
        return NoteType.TEXT;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }
}
