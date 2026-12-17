package com.noteservice.model;

public class MarkdownNote extends Note {

    private String markdown;

    @Override
    public NoteType getType() {
        return NoteType.MARKDOWN;
    }

    public String getMarkdown() {
        return markdown;
    }

    public void setMarkdown(String markdown) {
        this.markdown = markdown;
    }
}
