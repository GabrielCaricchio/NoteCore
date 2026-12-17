package com.noteservice.repository;

import com.noteservice.model.NoteRevision;

import java.util.List;

public interface NoteRevisionRepository {
    NoteRevision save(NoteRevision revision);
    List<NoteRevision> findByNoteIdAndUserIdOrderBySavedAtDesc(Long noteId, Long userId);
}
