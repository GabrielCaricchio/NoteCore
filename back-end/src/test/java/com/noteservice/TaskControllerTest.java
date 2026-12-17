package com.noteservice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.noteservice.auth.JwtUtil;
import com.noteservice.model.AuditLog;
import com.noteservice.repository.AuditLogRepository;
import com.noteservice.repository.inmemory.InMemoryStoreResetter;
import com.noteservice.task.dto.TaskRequest;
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

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@org.springframework.test.context.ActiveProfiles("test")
public class TaskControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private InMemoryStoreResetter storeResetter;

    private User user;
    private String token;

    @BeforeEach
    void setUp() {
        storeResetter.clearAll();
        user = userRepository.save(new User("Task User", "taskuser@notecore.com", "hash123"));
        token = jwtUtil.generateToken(user.getId(), user.getEmail(), user.getName());
    }

    @Test
    @DisplayName("Deve criar e listar tarefas do usuário (POST e GET /api/tasks) e gravar AuditLog")
    void deveCriarEListarTarefas() throws Exception {
        TaskRequest req = new TaskRequest("Finalizar documentação NoteCore", null, "2026-10-25", "pendente");

        String resp = mockMvc.perform(post("/api/tasks")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                .andExpect(header().string("Content-Security-Policy", containsString("default-src 'self'")))
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.title").value("Finalizar documentação NoteCore"))
                .andExpect(jsonPath("$.status").value("pendente"))
                .andReturn().getResponse().getContentAsString();

        Long taskId = objectMapper.readTree(resp).get("id").asLong();

        // Atualizar status
        TaskRequest updateReq = new TaskRequest("Finalizar documentação NoteCore", null, "2026-10-25", "concluida");
        mockMvc.perform(put("/api/tasks/" + taskId)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("concluida"));

        // Listar
        mockMvc.perform(get("/api/tasks")
                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].status").value("concluida"));

        // Deletar
        mockMvc.perform(delete("/api/tasks/" + taskId)
                .header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        // Listar vazio
        mockMvc.perform(get("/api/tasks")
                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        List<AuditLog> logs = auditLogRepository.findByUserIdOrderByCreatedAtDesc(user.getId(), 20);
        assertTrue(logs.stream().anyMatch(l ->
                "TASK_CREATE".equals(l.getAction()) && "TASK".equals(l.getTargetType()) && taskId.equals(l.getTargetId())));
        assertTrue(logs.stream().anyMatch(l ->
                "TASK_UPDATE".equals(l.getAction()) && "TASK".equals(l.getTargetType()) && taskId.equals(l.getTargetId())));
        assertTrue(logs.stream().anyMatch(l ->
                "TASK_DELETE".equals(l.getAction()) && "TASK".equals(l.getTargetType()) && taskId.equals(l.getTargetId())));
    }

    @Test
    @DisplayName("Deve retornar 401 Unauthorized sem JWT em /api/tasks/**")
    void deveRetornar401SemJwt() throws Exception {
        TaskRequest req = new TaskRequest("Sem auth", null, "2026-10-25", "pendente");

        mockMvc.perform(get("/api/tasks"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/tasks/1"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/tasks")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/tasks/1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/tasks/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Deve isolar tarefas entre usuários (multi-tenant)")
    void deveIsolarTarefasEntreUsuarios() throws Exception {
        TaskRequest req = new TaskRequest("Tarefa privada do usuário 1", null, "2026-10-25", "pendente");
        String created = mockMvc.perform(post("/api/tasks")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Long taskId = objectMapper.readTree(created).get("id").asLong();

        User other = userRepository.save(new User("Other Task User", "othertask@notecore.com", "hash456"));
        String otherToken = jwtUtil.generateToken(other.getId(), other.getEmail(), other.getName());

        mockMvc.perform(get("/api/tasks")
                .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        mockMvc.perform(get("/api/tasks/" + taskId)
                .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().is4xxClientError());

        mockMvc.perform(put("/api/tasks/" + taskId)
                .header("Authorization", "Bearer " + otherToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new TaskRequest("Sequestrada", null, null, "concluida"))))
                .andExpect(status().is4xxClientError());

        mockMvc.perform(delete("/api/tasks/" + taskId)
                .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().is4xxClientError());

        // Tarefa original permanece intacta para o usuário 1
        mockMvc.perform(get("/api/tasks/" + taskId)
                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Tarefa privada do usuário 1"));
    }
}
