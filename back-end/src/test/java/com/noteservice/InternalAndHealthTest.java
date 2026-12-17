package com.noteservice;

import com.noteservice.auth.JwtUtil;
import com.noteservice.dto.NoteRequest;
import com.noteservice.dto.NoteResponse;
import com.noteservice.model.AuditLog;
import com.noteservice.model.Note;
import com.noteservice.model.NoteType;
import com.noteservice.repository.AuditLogRepository;
import com.noteservice.repository.NoteRepository;
import com.noteservice.repository.inmemory.InMemoryStoreResetter;
import com.noteservice.service.NoteService;
import com.noteservice.user.User;
import com.noteservice.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@org.springframework.test.context.ActiveProfiles("test")
public class InternalAndHealthTest {

    private static final String TEST_CRON_SECRET = "test-cron-secret-16chars";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private NoteService noteService;

    @Autowired
    private NoteRepository noteRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private InMemoryStoreResetter storeResetter;

    @BeforeEach
    void setUp() {
        storeResetter.clearAll();
    }

    @Test
    @DisplayName("GET /api/health deve ser público e retornar 200 UP com headers de segurança")
    void healthEndpointPublico() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.service").value("notecore"))
                .andExpect(jsonPath("$.timestamp").isString());
    }

    @Test
    @DisplayName("POST /api/internal/purge-trash deve retornar 401 sem autorização ou com segredo inválido")
    void purgeTrashRejeitaSemOuComSegredoErrado() throws Exception {
        mockMvc.perform(post("/api/internal/purge-trash"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/internal/purge-trash")
                .header("Authorization", "Bearer segredo-errado"))
                .andExpect(status().isUnauthorized());

        User user = userRepository.save(new User("Normal User", "normal@notecore.com", "hash"));
        String userJwt = jwtUtil.generateToken(user.getId(), user.getEmail(), user.getName());
        mockMvc.perform(post("/api/internal/purge-trash")
                .header("Authorization", "Bearer " + userJwt))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /api/internal/purge-trash com CRON_SECRET válido purga notas expiradas e grava AuditLog(TRASH_PURGE)")
    void purgeTrashComSegredoValidoExecutaPurgaEAuditoria() throws Exception {
        User user = userRepository.save(new User("Trash User", "trash@notecore.com", "hash"));

        NoteResponse expired = noteService.create(new NoteRequest(
                NoteType.TEXT, "Nota Expirada", "Geral", "User", List.of(), "Antiga", null,
                "media", false, true, false), user.getId());
        NoteResponse recent = noteService.create(new NoteRequest(
                NoteType.TEXT, "Nota Recente", "Geral", "User", List.of(), "Recente", null,
                "media", false, true, false), user.getId());

        LocalDateTime now = LocalDateTime.now();
        Note expiredEntity = noteRepository.findById(expired.id()).orElseThrow();
        expiredEntity.setDeletedAt(now.minusDays(31));
        expiredEntity.setPurgeAt(now.minusDays(1));
        noteRepository.save(expiredEntity);

        Note recentEntity = noteRepository.findById(recent.id()).orElseThrow();
        recentEntity.setDeletedAt(now.minusDays(10));
        recentEntity.setPurgeAt(now.plusDays(20));
        noteRepository.save(recentEntity);

        mockMvc.perform(post("/api/internal/purge-trash")
                .header("Authorization", "Bearer " + TEST_CRON_SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purgedCount").value(1))
                .andExpect(jsonPath("$.executedAt").isString());

        assertTrue(noteRepository.findById(expired.id()).isEmpty());
        assertTrue(noteRepository.findById(recent.id()).isPresent());

        List<AuditLog> systemLogs = auditLogRepository.findByUserIdOrderByCreatedAtDesc(null, 10);
        assertTrue(systemLogs.stream().anyMatch(l ->
                "TRASH_PURGE".equals(l.getAction())
                        && "SYSTEM".equals(l.getTargetType())
                        && l.getCreatedAt() != null
                        && (l.getDetails() == null || !l.getDetails().contains(TEST_CRON_SECRET))));
    }
}
