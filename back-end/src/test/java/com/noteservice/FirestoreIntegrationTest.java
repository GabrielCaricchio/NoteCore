package com.noteservice;

import com.google.cloud.firestore.Firestore;
import com.noteservice.model.AuditLog;
import com.noteservice.model.ChecklistItem;
import com.noteservice.model.ChecklistNote;
import com.noteservice.model.Note;
import com.noteservice.model.NoteCategory;
import com.noteservice.model.NoteRevision;
import com.noteservice.model.NoteType;
import com.noteservice.model.TextNote;
import com.noteservice.repository.AuditLogRepository;
import com.noteservice.repository.CounterRepository;
import com.noteservice.repository.NoteCategoryRepository;
import com.noteservice.repository.NoteRepository;
import com.noteservice.repository.NoteRevisionRepository;
import com.noteservice.task.Task;
import com.noteservice.task.TaskRepository;
import com.noteservice.user.User;
import com.noteservice.user.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Tag("firestore-integration")
@EnabledIfEnvironmentVariable(named = "FIRESTORE_EMULATOR_HOST", matches = ".+")
@SpringBootTest(properties = {
        "notecore.jwt.secret=emulator-integration-secret-key-at-least-32-chars",
        "notecore.cron.secret=emulator-cron-secret-16chars",
        "notecore.seed.demo-user=false"
})
@ActiveProfiles("firestore-integration")
class FirestoreIntegrationTest {

    @Autowired
    private Firestore firestore;

    @Autowired
    private CounterRepository counterRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private NoteRepository noteRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private NoteCategoryRepository noteCategoryRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private NoteRevisionRepository noteRevisionRepository;

    @Test
    @DisplayName("Deve conectar ao Firestore Emulator via FirestoreConfig/FirebaseConfig e persistir nas 7 coleções")
    void devePersistirEConsultarNoFirestoreEmulator() {
        assertNotNull(firestore);

        long c1 = counterRepository.nextId("notes");
        long c2 = counterRepository.nextId("notes");
        assertTrue(c2 > c1);

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User user = userRepository.save(new User("Emulator User", "emu-" + suffix + "@notecore.com", "hash"));
        assertNotNull(user.getId());
        assertTrue(userRepository.findByEmailIgnoreCase("EMU-" + suffix + "@NOTECORE.COM").isPresent());

        TextNote text = new TextNote();
        text.setTitle("Emulator Note " + suffix);
        text.setCategory("Tecnologia");
        text.setAuthor("Emulator User");
        text.setContent("Conteúdo real no emulador");
        text.setTags(Set.of("firestore", "emulator"));
        text.setUser(user);
        Note savedText = noteRepository.save(text);
        assertNotNull(savedText.getId());

        ChecklistNote chk = new ChecklistNote();
        chk.setTitle("Emulator Checklist " + suffix);
        chk.setCategory("Operações");
        chk.setAuthor("Emulator User");
        chk.setItems(List.of(new ChecklistItem("Passo 1", true)));
        chk.setDeleted(true);
        chk.setDeletedAt(LocalDateTime.now().minusDays(35));
        chk.setPurgeAt(LocalDateTime.now().minusDays(5));
        chk.setUser(user);
        Note savedChk = noteRepository.save(chk);
        assertNotNull(savedChk.getId());

        Page<Note> searchPage = noteRepository.searchByUser(user.getId(), "Emulator Note", PageRequest.of(0, 10));
        assertEquals(1, searchPage.getTotalElements());

        Page<Note> filterPage = noteRepository.filterByUser(
                user.getId(), NoteType.TEXT, "Tecnologia", null, "firestore", PageRequest.of(0, 10));
        assertEquals(1, filterPage.getTotalElements());

        List<Note> expired = noteRepository.findExpiredTrash(Instant.now());
        assertTrue(expired.stream().anyMatch(n -> n.getId().equals(savedChk.getId())));

        NoteCategory cat = noteCategoryRepository.save(new NoteCategory("Categoria " + suffix, user));
        assertNotNull(cat.getId());
        assertTrue(noteCategoryRepository.findByIdAndUserId(cat.getId(), user.getId()).isPresent());

        Task task = taskRepository.save(new Task("Task " + suffix, savedText.getId(), "2026-12-17", "pendente", user));
        assertNotNull(task.getId());
        assertFalse(taskRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).isEmpty());

        NoteRevision revision = noteRevisionRepository.save(NoteRevision.fromNote(savedText));
        assertNotNull(revision.getId());
        assertEquals(1, noteRevisionRepository.findByNoteIdAndUserIdOrderBySavedAtDesc(
                savedText.getId(), user.getId()).size());

        AuditLog audit = auditLogRepository.save(new AuditLog(
                user.getId(), "NOTE_CREATE", "NOTE", savedText.getId(), "emulator_test"));
        assertNotNull(audit.getId());
        assertFalse(auditLogRepository.findByUserIdOrderByCreatedAtDesc(user.getId(), 5).isEmpty());
    }
}
