package com.noteservice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.noteservice.auth.JwtUtil;
import com.noteservice.dto.NoteRequest;
import com.noteservice.model.AuditLog;
import com.noteservice.model.CodeNote;
import com.noteservice.model.Note;
import com.noteservice.model.NoteType;
import com.noteservice.model.TextNote;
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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@org.springframework.test.context.ActiveProfiles("test")
class CategoryControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtUtil jwtUtil;
    @Autowired private UserRepository userRepository;
    @Autowired private NoteRepository noteRepository;
    @Autowired private NoteService noteService;
    @Autowired private AuditLogRepository auditLogRepository;
    @Autowired private InMemoryStoreResetter storeResetter;

    private User user;
    private String token;

    @BeforeEach
    void setUp() {
        storeResetter.clearAll();
        user = userRepository.save(new User("Category User", "categories@notecore.com", "hash"));
        token = jwtUtil.generateToken(user.getId(), user.getEmail(), user.getName());
    }

    @Test
    @DisplayName("Initializes standard categories and imports legacy non-code categories")
    void initializesCategoriesAndImportsExistingNotes() throws Exception {
        TextNote legacyNote = new TextNote();
        legacyNote.setTitle("Legacy note");
        legacyNote.setCategory("Pessoal");
        legacyNote.setContent("Legacy content");
        legacyNote.setUser(user);
        noteRepository.save(legacyNote);

        CodeNote codeNote = new CodeNote();
        codeNote.setTitle("Code note");
        codeNote.setCategory("Python");
        codeNote.setCode("print('legacy')");
        codeNote.setUser(user);
        noteRepository.save(codeNote);

        mockMvc.perform(get("/api/categories").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                .andExpect(header().string("Content-Security-Policy", containsString("default-src 'self'")))
                .andExpect(jsonPath("$", hasSize(8)))
                .andExpect(jsonPath("$[*].name", hasItem("Pessoal")))
                .andExpect(jsonPath("$[*].name", org.hamcrest.Matchers.not(hasItem("Python"))));
    }

    @Test
    @DisplayName("Creates, renames, and removes a category while updating only non-code notes and recording AuditLog")
    void managesCategoriesAndUpdatesExistingNotes() throws Exception {
        String created = mockMvc.perform(post("/api/categories")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Projetos\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Projetos"))
                .andReturn().getResponse().getContentAsString();
        long categoryId = objectMapper.readTree(created).get("id").asLong();

        Note text = noteRepository.findById(noteService.create(
                note(NoteType.TEXT, "Active project", "Projetos", false), user.getId()).id()).orElseThrow();
        Note trashed = noteRepository.findById(noteService.create(
                note(NoteType.MARKDOWN, "Trashed project", "Projetos", true), user.getId()).id()).orElseThrow();
        Note code = noteRepository.findById(noteService.create(
                note(NoteType.CODE, "Code category", "Projetos", false), user.getId()).id()).orElseThrow();

        mockMvc.perform(put("/api/categories/{id}", categoryId)
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Iniciativas\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Iniciativas"));

        assertEquals("Iniciativas", noteRepository.findById(text.getId()).orElseThrow().getCategory());
        assertEquals("Iniciativas", noteRepository.findById(trashed.getId()).orElseThrow().getCategory());
        assertEquals("Projetos", noteRepository.findById(code.getId()).orElseThrow().getCategory());

        mockMvc.perform(delete("/api/categories/{id}", categoryId).header("Authorization", bearer()))
                .andExpect(status().isNoContent());

        assertNull(noteRepository.findById(text.getId()).orElseThrow().getCategory());
        assertNull(noteRepository.findById(trashed.getId()).orElseThrow().getCategory());
        assertEquals("Projetos", noteRepository.findById(code.getId()).orElseThrow().getCategory());

        List<AuditLog> logs = auditLogRepository.findByUserIdOrderByCreatedAtDesc(user.getId(), 20);
        assertTrue(logs.stream().anyMatch(l ->
                "CATEGORY_CREATE".equals(l.getAction()) && "CATEGORY".equals(l.getTargetType()) && l.getTargetId().equals(categoryId)));
        assertTrue(logs.stream().anyMatch(l ->
                "CATEGORY_RENAME".equals(l.getAction()) && "CATEGORY".equals(l.getTargetType()) && l.getTargetId().equals(categoryId)));
        assertTrue(logs.stream().anyMatch(l ->
                "CATEGORY_DELETE".equals(l.getAction()) && "CATEGORY".equals(l.getTargetType()) && l.getTargetId().equals(categoryId)));
    }

    @Test
    @DisplayName("Category names are unique case-insensitively for each account")
    void rejectsDuplicateNamesIgnoringCase() throws Exception {
        mockMvc.perform(post("/api/categories")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Equipe\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/categories")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\" equipe \"}"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Category names are required and limited to 50 characters")
    void validatesCategoryNames() throws Exception {
        mockMvc.perform(post("/api/categories")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/categories")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("name", "x".repeat(51)))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Category catalog is isolated between users")
    void isolatesCategoryCatalogs() throws Exception {
        String created = mockMvc.perform(post("/api/categories")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Confidencial\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long categoryId = objectMapper.readTree(created).get("id").asLong();

        User other = userRepository.save(new User("Other User", "other-categories@notecore.com", "hash"));
        String otherToken = jwtUtil.generateToken(other.getId(), other.getEmail(), other.getName());
        mockMvc.perform(get("/api/categories").header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", org.hamcrest.Matchers.not(hasItem("Confidencial"))));

        mockMvc.perform(put("/api/categories/{id}", categoryId)
                        .header("Authorization", "Bearer " + otherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Invadida\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/categories/{id}", categoryId).header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Legacy category list endpoint keeps its string response")
    void keepsLegacyListEndpointCompatible() throws Exception {
        mockMvc.perform(get("/api/notes/categories").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(7)))
                .andExpect(jsonPath("$[0]", org.hamcrest.Matchers.instanceOf(String.class)));
    }

    @Test
    @DisplayName("Removed default categories stay removed after reloading the catalog")
    void doesNotReseedCategoriesAfterInitialization() throws Exception {
        String catalogJson = mockMvc.perform(get("/api/categories").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long categoryId = -1L;
        for (JsonNode category : objectMapper.readTree(catalogJson)) {
            if ("Financeiro".equals(category.path("name").asText())) {
                categoryId = category.path("id").asLong();
                break;
            }
        }
        assertTrue(categoryId > 0);

        mockMvc.perform(delete("/api/categories/{id}", categoryId).header("Authorization", bearer()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/categories").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(6)))
                .andExpect(jsonPath("$[*].name", org.hamcrest.Matchers.not(hasItem("Financeiro"))));
    }

    @Test
    @DisplayName("Returns 401 Unauthorized without JWT on /api/categories/**")
    void returns401WithoutJwt() throws Exception {
        mockMvc.perform(get("/api/categories")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Teste\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/categories/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Teste\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/categories/1")).andExpect(status().isUnauthorized());
    }

    private NoteRequest note(NoteType type, String title, String category, boolean deleted) {
        return new NoteRequest(type, title, category, "Category User", List.of(),
                type == NoteType.CODE ? "print('ok')" : (type == NoteType.MARKDOWN ? "# Test" : "Body"),
                null, "media", false, deleted);
    }

    private String bearer() {
        return "Bearer " + token;
    }
}
