package com.noteservice;

import com.noteservice.dto.ChecklistItemDto;
import com.noteservice.dto.NoteRequest;
import com.noteservice.dto.NoteResponse;
import com.noteservice.exception.BusinessRuleException;
import com.noteservice.exception.NoteNotFoundException;
import com.noteservice.model.AuditLog;
import com.noteservice.model.Note;
import com.noteservice.model.NoteRevision;
import com.noteservice.model.NoteType;
import com.noteservice.repository.AuditLogRepository;
import com.noteservice.repository.NoteRepository;
import com.noteservice.repository.NoteRevisionRepository;
import com.noteservice.repository.inmemory.InMemoryStoreResetter;
import com.noteservice.service.NoteService;
import com.noteservice.service.TrashPurgeService;
import com.noteservice.user.User;
import com.noteservice.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Testes de Integração da Camada de Serviço (NoteService).
 */
@SpringBootTest
@org.springframework.test.context.ActiveProfiles("test")
public class NoteServiceTest {

    @Autowired
    private NoteService noteService;

    @Autowired
    private NoteRepository noteRepository;

    @Autowired
    private TrashPurgeService trashPurgeService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private NoteRevisionRepository noteRevisionRepository;

    @Autowired
    private InMemoryStoreResetter storeResetter;

    private User user;
    private NoteRequest textNoteRequest;
    private NoteRequest markdownNoteRequest;
    private NoteRequest checklistNoteRequest;

    @BeforeEach
    void setUp() {
        storeResetter.clearAll();
        user = userRepository.save(new User("Note Tester", "noteservice@notecore.com", "hash123"));

        textNoteRequest = new NoteRequest(
                NoteType.TEXT,
                "Anotação de Teste 1",
                "Backend",
                "Pessoa 2",
                List.of("java", "spring"),
                "Conteúdo da anotação em texto puro",
                null
        );

        markdownNoteRequest = new NoteRequest(
                NoteType.MARKDOWN,
                "Guia de Markdown",
                "Documentação",
                "Pessoa 1",
                List.of("markdown", "docs"),
                "# Título Principal\n\nTexto em negrito e lista.",
                null
        );

        checklistNoteRequest = new NoteRequest(
                NoteType.CHECKLIST,
                "Tarefas do Sprint",
                "Planejamento",
                "Equipe",
                List.of("scrum", "sprint"),
                null,
                List.of(
                        new ChecklistItemDto("Criar controllers", true),
                        new ChecklistItemDto("Implementar paginação", false)
                )
        );
    }

    @Test
    @DisplayName("[PESSOA 1 + 2] Deve criar uma nota de texto puro com tags, autor e categoria")
    void deveCriarNotaTextoComSucesso() {
        NoteResponse response = noteService.create(textNoteRequest, user.getId());

        assertNotNull(response.id());
        assertEquals("Anotação de Teste 1", response.title());
        assertEquals(NoteType.TEXT, response.type());
        assertEquals("Backend", response.category());
        assertEquals("Pessoa 2", response.author());
        assertTrue(response.tags().contains("java"));
        assertTrue(response.tags().contains("spring"));
        assertEquals("Conteúdo da anotação em texto puro", response.content());
        assertNotNull(response.createdAt());
    }

    @Test
    @DisplayName("[PESSOA 1] Deve criar nota de checklist com itens e tags")
    void deveCriarNotaChecklistComSucesso() {
        NoteResponse response = noteService.create(checklistNoteRequest, user.getId());

        assertNotNull(response.id());
        assertEquals(NoteType.CHECKLIST, response.type());
        assertEquals(2, response.items().size());
        assertTrue(response.items().get(0).done());
        assertFalse(response.items().get(1).done());
    }

    @Test
    @DisplayName("[PESSOA 1] Deve criar nota de código (CodeNote) com sucesso")
    void deveCriarNotaCodigoComSucesso() {
        NoteRequest codeRequest = new NoteRequest(
                NoteType.CODE,
                "Exemplo de Código Java",
                "Backend",
                "Dev",
                List.of("java", "snippet"),
                "public class Hello { public static void main(String[] args) { System.out.println(\"NoteCore\"); } }",
                null
        );
        NoteResponse response = noteService.create(codeRequest, user.getId());

        assertNotNull(response.id());
        assertEquals(NoteType.CODE, response.type());
        assertTrue(response.content().contains("System.out.println"));
    }

    @Test
    @DisplayName("[PESSOA 1] Não deve permitir título duplicado ao criar")
    void naoDevePermitirTituloDuplicado() {
        noteService.create(textNoteRequest, user.getId());

        assertThrows(BusinessRuleException.class, () -> {
            noteService.create(textNoteRequest, user.getId());
        });
    }

    @Test
    @DisplayName("[PESSOA 1] Deve falhar ao buscar ID inexistente")
    void deveFalharAoBuscarIdInexistente() {
        assertThrows(NoteNotFoundException.class, () -> {
            noteService.findById(999999L, user.getId());
        });
    }

    @Test
    @DisplayName("Deve atualizar nota de texto com sucesso")
    void deveAtualizarNotaTextoComSucesso() {
        NoteResponse created = noteService.create(textNoteRequest, user.getId());

        NoteRequest updateReq = new NoteRequest(
                NoteType.TEXT,
                "Título Atualizado",
                "Frontend",
                "Pessoa Atualizada",
                List.of("react", "vue"),
                "Novo conteúdo atualizado",
                null,
                "alta",
                true,
                false
        );

        NoteResponse updated = noteService.update(created.id(), updateReq, user.getId());

        assertEquals("Título Atualizado", updated.title());
        assertEquals("Frontend", updated.category());
        assertEquals("Pessoa Atualizada", updated.author());
        assertEquals("Novo conteúdo atualizado", updated.content());
        assertEquals("alta", updated.urgency());
        assertTrue(updated.favorite());
        assertEquals(2, updated.tags().size());
        assertTrue(updated.tags().contains("react"));
        assertTrue(updated.tags().contains("vue"));
    }

    @Test
    @DisplayName("Deve atualizar nota de checklist com sucesso")
    void deveAtualizarNotaChecklistComSucesso() {
        NoteResponse created = noteService.create(checklistNoteRequest, user.getId());

        NoteRequest updateReq = new NoteRequest(
                NoteType.CHECKLIST,
                "Tarefas Atualizadas",
                "Planejamento",
                "Equipe",
                List.of("scrum"),
                null,
                List.of(
                        new ChecklistItemDto("Item 1 alterado", false),
                        new ChecklistItemDto("Item 2 alterado", true),
                        new ChecklistItemDto("Item 3 novo", false)
                )
        );

        NoteResponse updated = noteService.update(created.id(), updateReq, user.getId());

        assertEquals("Tarefas Atualizadas", updated.title());
        assertEquals(3, updated.items().size());
        assertEquals("Item 1 alterado", updated.items().get(0).text());
        assertFalse(updated.items().get(0).done());
        assertTrue(updated.items().get(1).done());
    }

    @Test
    @DisplayName("[PESSOA 2] Deve buscar notas por termo chave (Search)")
    void deveBuscarNotasPorTermoChave() {
        noteService.create(textNoteRequest, user.getId());
        noteService.create(markdownNoteRequest, user.getId());

        Page<NoteResponse> result = noteService.search("markdown", PageRequest.of(0, 10), user.getId());

        assertFalse(result.isEmpty());
        assertEquals(1, result.getTotalElements());
        assertEquals("Guia de Markdown", result.getContent().get(0).title());
    }

    @Test
    @DisplayName("[PESSOA 2] Deve filtrar notas por tipo e tag combinados (Filter)")
    void deveFiltrarNotasPorTipoETag() {
        noteService.create(textNoteRequest, user.getId());
        noteService.create(checklistNoteRequest, user.getId());

        Page<NoteResponse> result = noteService.filter(NoteType.CHECKLIST, null, null, "scrum",
                PageRequest.of(0, 10), user.getId());

        assertEquals(1, result.getTotalElements());
        assertEquals("Tarefas do Sprint", result.getContent().get(0).title());
    }

    @Test
    @DisplayName("[PESSOA 2] Deve adicionar e remover tags de uma nota existente")
    void deveAdicionarERemoverTags() {
        NoteResponse created = noteService.create(textNoteRequest, user.getId());

        NoteResponse updatedWithTag = noteService.addTags(created.id(), List.of("microservices", "firestore"), user.getId());
        assertTrue(updatedWithTag.tags().contains("microservices"));
        assertTrue(updatedWithTag.tags().contains("firestore"));

        NoteResponse afterRemoval = noteService.removeTag(created.id(), "microservices", user.getId());
        assertFalse(afterRemoval.tags().contains("microservices"));
        assertTrue(afterRemoval.tags().contains("firestore"));
    }

    @Test
    @DisplayName("[PESSOA 2] Deve listar todas as tags distintas do sistema")
    void deveListarTodasAsTagsDistintas() {
        noteService.create(textNoteRequest, user.getId());
        noteService.create(markdownNoteRequest, user.getId());

        List<String> tags = noteService.findAllTags(user.getId());
        assertTrue(tags.contains("java"));
        assertTrue(tags.contains("spring"));
        assertTrue(tags.contains("markdown"));
        assertTrue(tags.contains("docs"));
    }

    @Test
    @DisplayName("Deve marcar a nota como concluída e preservar o estado em atualizações sem o campo")
    void deveMarcarNotaComoConcluida() {
        NoteResponse created = noteService.create(textNoteRequest, user.getId());
        assertFalse(created.completed());

        NoteRequest complete = new NoteRequest(NoteType.TEXT, "Anotação de Teste 1", "Backend", "Pessoa 2",
                List.of("java"), "Conteúdo da anotação em texto puro", null, "media", false, false, true);
        assertTrue(noteService.update(created.id(), complete, user.getId()).completed());

        NoteRequest withoutField = new NoteRequest(NoteType.TEXT, "Anotação de Teste 1", "Backend", "Pessoa 2",
                List.of("java"), "Conteúdo editado", null);
        NoteResponse edited = noteService.update(created.id(), withoutField, user.getId());
        assertTrue(edited.completed());

        NoteRequest undo = new NoteRequest(NoteType.TEXT, "Anotação de Teste 1", "Backend", "Pessoa 2",
                List.of("java"), "Conteúdo editado", null, "media", false, false, false);
        assertFalse(noteService.update(created.id(), undo, user.getId()).completed());
    }

    @Test
    @DisplayName("Fail-closed: deve rejeitar userId nulo sem nunca criar dev@notecore.com")
    void deveRejeitarUserIdNuloFailClosed() {
        assertAuthRejection(() -> noteService.create(textNoteRequest, null));
        assertAuthRejection(() -> noteService.findAll((Long) null));
        assertAuthRejection(() -> noteService.findAll(PageRequest.of(0, 10), null));
        assertAuthRejection(() -> noteService.findById(1L, null));
        assertAuthRejection(() -> noteService.update(1L, textNoteRequest, null));
        assertAuthRejection(() -> noteService.delete(1L, null));
        assertAuthRejection(() -> noteService.search("java", PageRequest.of(0, 10), null));
        assertAuthRejection(() -> noteService.filter(null, null, null, null, PageRequest.of(0, 10), null));
        assertAuthRejection(() -> noteService.findAllTags(null));

        assertTrue(userRepository.findByEmailIgnoreCase("dev@notecore.com").isEmpty(),
                "Nunca deve criar fallback dev@notecore.com");
    }

    @Test
    @DisplayName("Deve salvar NoteRevision com estado anterior antes de sobrescrever em update")
    void deveSalvarNoteRevisionAntesDeSobrescreverEmUpdate() {
        NoteResponse created = noteService.create(textNoteRequest, user.getId());

        NoteRequest v2 = new NoteRequest(
                NoteType.TEXT,
                "Título V2",
                "Arquitetura",
                "Autor V2",
                List.of("cloud", "firestore"),
                "Conteúdo V2",
                null,
                "alta",
                true,
                false,
                true
        );
        noteService.update(created.id(), v2, user.getId());

        List<NoteRevision> revisionsAfterFirstUpdate =
                noteRevisionRepository.findByNoteIdAndUserIdOrderBySavedAtDesc(created.id(), user.getId());
        assertEquals(1, revisionsAfterFirstUpdate.size());

        NoteRevision rev1 = revisionsAfterFirstUpdate.get(0);
        assertNotNull(rev1.getId());
        assertEquals(created.id(), rev1.getNoteId());
        assertEquals(user.getId(), rev1.getUserId());
        assertEquals("TEXT", String.valueOf(rev1.getNoteType()));
        assertEquals("Anotação de Teste 1", rev1.getTitle());
        assertEquals("Backend", rev1.getCategory());
        assertEquals("Pessoa 2", rev1.getAuthor());
        assertEquals("Conteúdo da anotação em texto puro", rev1.getContent());
        assertTrue(rev1.getTags().contains("java"));
        assertTrue(rev1.getTags().contains("spring"));
        assertEquals("media", rev1.getUrgency());
        assertFalse(rev1.isFavorite());
        assertFalse(rev1.isDeleted());
        assertFalse(rev1.isCompleted());
        assertNotNull(rev1.getSavedAt());

        NoteRequest v3 = new NoteRequest(
                NoteType.TEXT,
                "Título V3",
                "Arquitetura",
                "Autor V3",
                List.of("vercel"),
                "Conteúdo V3",
                null
        );
        noteService.update(created.id(), v3, user.getId());

        List<NoteRevision> revisionsAfterSecondUpdate =
                noteRevisionRepository.findByNoteIdAndUserIdOrderBySavedAtDesc(created.id(), user.getId());
        assertEquals(2, revisionsAfterSecondUpdate.size());
        assertEquals("Título V2", revisionsAfterSecondUpdate.get(0).getTitle());
        assertEquals("Conteúdo V2", revisionsAfterSecondUpdate.get(0).getContent());
        assertTrue(revisionsAfterSecondUpdate.get(0).isFavorite());
        assertTrue(revisionsAfterSecondUpdate.get(0).isCompleted());
        assertEquals("Anotação de Teste 1", revisionsAfterSecondUpdate.get(1).getTitle());

        NoteResponse checklistCreated = noteService.create(checklistNoteRequest, user.getId());
        NoteRequest checklistUpdate = new NoteRequest(
                NoteType.CHECKLIST,
                "Tarefas do Sprint V2",
                "Planejamento",
                "Equipe",
                List.of("scrum"),
                null,
                List.of(new ChecklistItemDto("Novo item único", false))
        );
        noteService.update(checklistCreated.id(), checklistUpdate, user.getId());

        List<NoteRevision> checklistRevs =
                noteRevisionRepository.findByNoteIdAndUserIdOrderBySavedAtDesc(checklistCreated.id(), user.getId());
        assertEquals(1, checklistRevs.size());
        assertNotNull(checklistRevs.get(0).getItems());
        assertEquals(2, checklistRevs.get(0).getItems().size());
    }

    @Test
    @DisplayName("Deve preencher deletedAt e purgeAt (+30 dias) na lixeira e limpar ambos na restauração")
    void devePreencherDeletedAtEPurgeAtNaLixeiraELimparNaRestauracao() {
        NoteResponse created = noteService.create(textNoteRequest, user.getId());

        NoteRequest moveToTrash = new NoteRequest(
                NoteType.TEXT,
                "Anotação de Teste 1",
                "Backend",
                "Pessoa 2",
                List.of("java", "spring"),
                "Conteúdo da anotação em texto puro",
                null,
                "media",
                false,
                true,
                false
        );
        noteService.update(created.id(), moveToTrash, user.getId());

        Note trashed = noteRepository.findByIdAndUserId(created.id(), user.getId()).orElseThrow();
        assertTrue(trashed.isDeleted());
        assertNotNull(trashed.getDeletedAt());
        assertNotNull(trashed.getPurgeAt());
        assertEquals(30, ChronoUnit.DAYS.between(trashed.getDeletedAt(), trashed.getPurgeAt()));

        NoteRequest restore = new NoteRequest(
                NoteType.TEXT,
                "Anotação de Teste 1",
                "Backend",
                "Pessoa 2",
                List.of("java", "spring"),
                "Conteúdo da anotação em texto puro",
                null,
                "media",
                false,
                false,
                false
        );
        noteService.update(created.id(), restore, user.getId());

        Note restored = noteRepository.findByIdAndUserId(created.id(), user.getId()).orElseThrow();
        assertFalse(restored.isDeleted());
        assertNull(restored.getDeletedAt());
        assertNull(restored.getPurgeAt());
    }

    @Test
    @DisplayName("Deve excluir definitivamente apenas notas na lixeira expiradas (> 30 dias)")
    void deveExcluirNotasDaLixeiraAposTrintaDias() {
        NoteResponse old = noteService.create(textNoteRequest, user.getId());
        NoteResponse recent = noteService.create(markdownNoteRequest, user.getId());
        NoteResponse active = noteService.create(checklistNoteRequest, user.getId());

        noteService.update(old.id(), new NoteRequest(NoteType.TEXT, "Anotação de Teste 1", "Backend", "Pessoa 2",
                List.of("java"), "Conteúdo da anotação em texto puro", null, "media", false, true, null), user.getId());
        noteService.update(recent.id(), new NoteRequest(NoteType.MARKDOWN, "Guia de Markdown", "Documentação", "Pessoa 1",
                List.of("markdown"), "# Guia", null, "media", false, true, null), user.getId());

        LocalDateTime now = LocalDateTime.now();
        Note oldNote = noteRepository.findById(old.id()).orElseThrow();
        oldNote.setDeletedAt(now.minusDays(31));
        oldNote.setPurgeAt(now.minusDays(1));
        noteRepository.save(oldNote);

        Note recentNote = noteRepository.findById(recent.id()).orElseThrow();
        recentNote.setDeletedAt(now.minusDays(29));
        recentNote.setPurgeAt(now.plusDays(1));
        noteRepository.save(recentNote);

        int removed = trashPurgeService.purgeExpired(now);

        assertEquals(1, removed);
        assertThrows(NoteNotFoundException.class, () -> noteService.findById(old.id(), user.getId()));
        assertNotNull(noteService.findById(recent.id(), user.getId()));
        assertNotNull(noteService.findById(active.id(), user.getId()));
    }

    @Test
    @DisplayName("Deve gravar AuditLog em create, update e delete sem vazamento de segredos")
    void deveGravarAuditLogEmOperacoesDeNotaSemSegredos() {
        NoteResponse created = noteService.create(textNoteRequest, user.getId());

        NoteRequest updateReq = new NoteRequest(
                NoteType.TEXT,
                "Anotação Auditada",
                "Backend",
                "Pessoa 2",
                List.of("audit"),
                "Conteúdo alterado",
                null
        );
        noteService.update(created.id(), updateReq, user.getId());
        noteService.delete(created.id(), user.getId());

        List<AuditLog> logs = auditLogRepository.findByUserIdOrderByCreatedAtDesc(user.getId(), 20);
        assertTrue(logs.size() >= 3);

        assertTrue(logs.stream().anyMatch(l ->
                "NOTE_CREATE".equals(l.getAction())
                        && "NOTE".equals(l.getTargetType())
                        && created.id().equals(l.getTargetId())));
        assertTrue(logs.stream().anyMatch(l ->
                "NOTE_UPDATE".equals(l.getAction())
                        && "NOTE".equals(l.getTargetType())
                        && created.id().equals(l.getTargetId())));
        assertTrue(logs.stream().anyMatch(l ->
                "NOTE_DELETE".equals(l.getAction())
                        && "NOTE".equals(l.getTargetType())
                        && created.id().equals(l.getTargetId())));

        for (AuditLog log : logs) {
            assertNotNull(log.getId());
            assertNotNull(log.getCreatedAt());
            if (log.getDetails() != null) {
                assertFalse(log.getDetails().contains("hash123"));
                assertFalse(log.getDetails().contains("test-secret-key"));
                assertFalse(log.getDetails().contains("Bearer "));
            }
        }
    }

    private void assertAuthRejection(org.junit.jupiter.api.function.Executable executable) {
        RuntimeException ex = assertThrows(RuntimeException.class, executable);
        assertTrue(ex instanceof AccessDeniedException || ex instanceof AuthenticationCredentialsNotFoundException,
                "Esperado AccessDeniedException ou AuthenticationCredentialsNotFoundException, mas foi: " + ex.getClass());
    }
}
