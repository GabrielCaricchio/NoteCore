package com.noteservice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.noteservice.auth.dto.LoginRequest;
import com.noteservice.auth.dto.SignupRequest;
import com.noteservice.model.AuditLog;
import com.noteservice.repository.AuditLogRepository;
import com.noteservice.repository.inmemory.InMemoryStoreResetter;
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

import java.time.LocalDateTime;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@org.springframework.test.context.ActiveProfiles("test")
public class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private InMemoryStoreResetter storeResetter;

    @BeforeEach
    void setUp() {
        storeResetter.clearAll();
    }

    @Test
    @DisplayName("Deve registrar um novo usuário com sucesso (POST /api/auth/register) e gravar AuditLog(REGISTER)")
    void deveRegistrarUsuarioComSucesso() throws Exception {
        SignupRequest request = new SignupRequest("Carlos Silva", "carlos@notecore.com", "senhaSegura123");

        String body = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                .andExpect(header().string("Content-Security-Policy", containsString("default-src 'self'")))
                .andExpect(jsonPath("$.token").isString())
                .andExpect(jsonPath("$.email").value("carlos@notecore.com"))
                .andExpect(jsonPath("$.name").value("Carlos Silva"))
                .andReturn().getResponse().getContentAsString();

        Long userId = objectMapper.readTree(body).get("userId").asLong();
        User saved = userRepository.findById(userId).orElseThrow();
        assertNotNull(saved.getCreatedAt());
        assertNotNull(saved.getUpdatedAt());
        assertEquals(0, saved.getFailedLoginAttempts());

        List<AuditLog> logs = auditLogRepository.findByUserIdOrderByCreatedAtDesc(userId, 10);
        assertTrue(logs.stream().anyMatch(l ->
                "REGISTER".equals(l.getAction()) && "USER".equals(l.getTargetType()) && userId.equals(l.getTargetId())));
        logs.forEach(l -> {
            if (l.getDetails() != null) {
                assertFalse(l.getDetails().contains("senhaSegura123"));
                assertFalse(l.getDetails().contains(saved.getPasswordHash()));
            }
        });
    }

    @Test
    @DisplayName("Deve falhar ao tentar registrar com e-mail duplicado")
    void deveFalharEmailDuplicado() throws Exception {
        SignupRequest request = new SignupRequest("Carlos Silva", "carlos@notecore.com", "senhaSegura123");

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("Já existe uma conta")));
    }

    @Test
    @DisplayName("Deve realizar login com credenciais corretas (POST /api/auth/login) e gravar AuditLog(LOGIN_SUCCESS)")
    void deveFazerLoginComSucesso() throws Exception {
        SignupRequest signup = new SignupRequest("Beatriz Lima", "beatriz@notecore.com", "senha123456");
        String regResp = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(signup)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Long userId = objectMapper.readTree(regResp).get("userId").asLong();

        LoginRequest login = new LoginRequest("beatriz@notecore.com", "senha123456");
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(login)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isString())
                .andExpect(jsonPath("$.email").value("beatriz@notecore.com"))
                .andExpect(jsonPath("$.name").value("Beatriz Lima"));

        User logged = userRepository.findById(userId).orElseThrow();
        assertNotNull(logged.getLastLoginAt());
        assertEquals(0, logged.getFailedLoginAttempts());
        assertNull(logged.getLockedUntil());

        List<AuditLog> logs = auditLogRepository.findByUserIdOrderByCreatedAtDesc(userId, 10);
        assertTrue(logs.stream().anyMatch(l ->
                "LOGIN_SUCCESS".equals(l.getAction()) && "USER".equals(l.getTargetType()) && userId.equals(l.getTargetId())));
    }

    @Test
    @DisplayName("Deve falhar ao tentar login com senha incorreta e gravar AuditLog(LOGIN_FAILED)")
    void deveFalharLoginSenhaIncorreta() throws Exception {
        SignupRequest signup = new SignupRequest("Beatriz Lima", "beatriz2@notecore.com", "senha123456");
        String regResp = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(signup)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Long userId = objectMapper.readTree(regResp).get("userId").asLong();

        LoginRequest login = new LoginRequest("beatriz2@notecore.com", "senhaErrada");
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(login)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("inválidos")));

        User user = userRepository.findById(userId).orElseThrow();
        assertEquals(1, user.getFailedLoginAttempts());

        List<AuditLog> logs = auditLogRepository.findByUserIdOrderByCreatedAtDesc(userId, 10);
        assertTrue(logs.stream().anyMatch(l -> "LOGIN_FAILED".equals(l.getAction())));
        logs.forEach(l -> {
            if (l.getDetails() != null) {
                assertFalse(l.getDetails().contains("senhaErrada"));
                assertFalse(l.getDetails().contains("senha123456"));
            }
        });
    }

    @Test
    @DisplayName("Brute-force: deve bloquear conta após 5 falhas por 15 min e retornar 429 na 6ª tentativa mesmo com senha correta")
    void deveBloquearContaAposCincoFalhasERetornar429() throws Exception {
        SignupRequest signup = new SignupRequest("Alvo BruteForce", "brute@notecore.com", "SenhaForte123");
        String regResp = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(signup)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Long userId = objectMapper.readTree(regResp).get("userId").asLong();

        LoginRequest wrongLogin = new LoginRequest("brute@notecore.com", "SenhaErrada");
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(wrongLogin)))
                    .andExpect(status().isConflict());
        }

        User lockedUser = userRepository.findById(userId).orElseThrow();
        assertEquals(5, lockedUser.getFailedLoginAttempts());
        assertNotNull(lockedUser.getLockedUntil());
        assertTrue(lockedUser.getLockedUntil().isAfter(LocalDateTime.now().plusMinutes(10)));

        // 6ª tentativa com a senha CORRETA deve retornar 429 Too Many Requests
        LoginRequest validLogin = new LoginRequest("brute@notecore.com", "SenhaForte123");
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(validLogin)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429));

        List<AuditLog> logs = auditLogRepository.findByUserIdOrderByCreatedAtDesc(userId, 20);
        long failedCount = logs.stream().filter(l -> "LOGIN_FAILED".equals(l.getAction())).count();
        assertTrue(failedCount >= 6);
    }

    @Test
    @DisplayName("Brute-force: deve permitir login válido e zerar tentativas após expiração de lockedUntil")
    void deveDesbloquearAposExpiracaoDoLockedUntil() throws Exception {
        SignupRequest signup = new SignupRequest("Usuario Desbloqueio", "unlock@notecore.com", "SenhaForte123");
        String regResp = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(signup)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Long userId = objectMapper.readTree(regResp).get("userId").asLong();

        LoginRequest wrongLogin = new LoginRequest("unlock@notecore.com", "Errada");
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(wrongLogin)))
                    .andExpect(status().isConflict());
        }

        // Simula expiração da janela de 15 minutos
        User user = userRepository.findById(userId).orElseThrow();
        user.setLockedUntil(LocalDateTime.now().minusMinutes(1));
        userRepository.save(user);

        LoginRequest validLogin = new LoginRequest("unlock@notecore.com", "SenhaForte123");
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(validLogin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isString());

        User unlocked = userRepository.findById(userId).orElseThrow();
        assertEquals(0, unlocked.getFailedLoginAttempts());
        assertNull(unlocked.getLockedUntil());
        assertNotNull(unlocked.getLastLoginAt());

        List<AuditLog> logs = auditLogRepository.findByUserIdOrderByCreatedAtDesc(userId, 20);
        assertTrue(logs.stream().anyMatch(l -> "LOGIN_SUCCESS".equals(l.getAction())));
    }
}
