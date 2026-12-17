package com.noteservice.model;

public class CodeNote extends Note {

    private String code;

    @Override
    public NoteType getType() {
        return NoteType.CODE;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }
}
