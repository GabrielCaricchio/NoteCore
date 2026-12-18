package com.noteservice;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Perfil demo: o deploy público (Render) precisa subir sem nenhum segredo —
 * sem credencial Firebase, sem JWT_SECRET e sem CRON_SECRET — usando os
 * repositórios em memória e o usuário demo semeado.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
public class DemoProfileTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("demo: contexto sobe sem Firebase e /api/health responde 200 UP")
    void healthPublicoNoDemo() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    @DisplayName("demo: usuário demo semeado consegue fazer login")
    void loginUsuarioDemo() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"ana.moura@notecore.com","password":"notecore123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isString())
                .andExpect(jsonPath("$.email").value("ana.moura@notecore.com"));
    }
}
