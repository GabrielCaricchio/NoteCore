# SDD 03 — Contrato da API REST, Regras de Domínio e Plano TDD

- **Projeto:** NoteCore (`com.noteservice`)
- **Escopo:** Contrato imutável da API REST consumida por `front-end/js/api.js` e `front-end/js/app.js`, novos endpoints de saúde e purga interna, regras de negócio (revisões, auditoria, categorias, lixeira) e matriz completa de testes TDD.
- **Status:** Especificação Normativa (SDD) — Fonte de Verdade para Implementação e TDD.

---

## 1. Garantia de Compatibilidade com o Front-end (`front-end/js/api.js`)

O front-end permanece **100% inalterado**. Todas as respostas JSON devem preservar exatamente:
1. Nomes de campos, tipos primitivos e formatos de data (`LocalDateTime` serializado como ISO-8601 string, ex.: `"2026-10-25T14:30:00"` ou com nanos/fração compatível com `.split("T")[0]` e `.split("T")[1].slice(0, 5)` em `app.js`).
2. IDs numéricos `Long` (`id`, `userId`, `relatedNoteId`).
3. Estrutura `Page<NoteResponse>` do Spring Data (`content`, `totalElements`, `totalPages`, `size`, `number`, `empty`, etc.) para endpoints paginados.
4. Estrutura `ErrorResponse`:
   ```json
   {
     "status": 400,
     "error": "Bad Request",
     "message": "Mensagem principal",
     "messages": ["Mensagem principal"],
     "timestamp": "2026-10-25T14:30:00"
   }
   ```
   (`front-end/js/api.js` lê `data.message || data.error` para exibir mensagens ao usuário.)

---

## 2. Catálogo de Endpoints REST

### 2.1 Autenticação (`/api/auth`) — Público (`permitAll`)

| Método | Rota | Request Body | Resposta `200 OK` | Erros |
|---|---|---|---|---|
| `POST` | `/api/auth/register` | `{ "name": String (NotBlank, <=100), "email": String (NotBlank, Email, <=150), "password": String (NotBlank, 6..100) }` | `AuthResponse`: `{ "token": String, "userId": Long, "name": String, "email": String }` | `400` validação, `409` e-mail duplicado |
| `POST` | `/api/auth/login` | `{ "email": String (NotBlank, Email), "password": String (NotBlank) }` | `AuthResponse`: `{ "token": String, "userId": Long, "name": String, "email": String }` | `400` validação, `409` credenciais inválidas, `429` conta bloqueada por brute-force |

### 2.2 Notas (`/api/notes`) — Autenticado (`Bearer <JWT>`)

#### `NoteRequest` (POST `/api/notes` e PUT `/api/notes/{id}`)
```json
{
  "type": "TEXT | MARKDOWN | CHECKLIST | CODE",
  "title": "String (NotBlank, max 120)",
  "category": "String (nullable, max 50)",
  "author": "String (nullable, max 100)",
  "tags": ["String"],
  "content": "String (nullable; obrigatório para TEXT/MARKDOWN/CODE)",
  "items": [{ "text": "String (NotBlank, max 255)", "done": true }],
  "urgency": "alta | media | baixa",
  "favorite": false,
  "deleted": false,
  "completed": false
}
```
#### `NoteResponse` (`@JsonInclude(NON_NULL)`)
```json
{
  "id": 1,
  "type": "TEXT",
  "title": "Título",
  "category": "Tecnologia",
  "author": "Ana Moura",
  "tags": ["java", "spring"],
  "content": "Texto ou '[x] Item'",
  "items": [{ "text": "Item", "done": true }],
  "createdAt": "2026-10-25T14:30:00",
  "updatedAt": "2026-10-25T14:30:00",
  "favorite": false,
  "deleted": false,
  "urgency": "media",
  "completed": false
}
```

| Método | Rota | Parâmetros / Body | Resposta | Erros |
|---|---|---|---|---|
| `POST` | `/api/notes` | `NoteRequest` | `201 Created` + header `Location: .../api/notes/{id}` + `NoteResponse` | `400`, `401`, `409` título duplicado |
| `GET` | `/api/notes/{id}` | Path `id: Long` | `200 OK` + `NoteResponse` | `401`, `404` |
| `PUT` | `/api/notes/{id}` | Path `id: Long`, `NoteRequest` | `200 OK` + `NoteResponse` | `400`, `401`, `404`, `409` alteração de `type` ou título duplicado |
| `DELETE` | `/api/notes/{id}` | Path `id: Long` | `204 No Content` | `401`, `404` |
| `GET` | `/api/notes` | `Pageable` (default `page=0, size=50, sort=createdAt,DESC`) | `200 OK` + `Page<NoteResponse>` (somente `deleted=false` do usuário) | `401` |
| `GET` | `/api/notes/all` | — | `200 OK` + `List<NoteResponse>` (ativas + lixeira do usuário) | `401` |
| `GET` | `/api/notes/search` | `q: String`, `Pageable` (default `size=20, sort=updatedAt,DESC`) | `200 OK` + `Page<NoteResponse>` | `400` se `q` ausente, `401` |
| `GET` | `/api/notes/filter` | `type?`, `category?`, `author?`, `tag?`, `Pageable` (default `size=20, sort=updatedAt,DESC`) | `200 OK` + `Page<NoteResponse>` | `401` |
| `GET` | `/api/notes/tags` | — | `200 OK` + `List<String>` (tags distintas ordenadas de notas `deleted=false`) | `401` |
| `GET` | `/api/notes/categories` | — | `200 OK` + `List<String>` (nomes do catálogo de categorias do usuário) | `401` |
| `POST` | `/api/notes/{id}/tags` | `{ "tags": ["String"] }` (`@NotEmpty`) | `200 OK` + `NoteResponse` | `400`, `401`, `404` |
| `DELETE` | `/api/notes/{id}/tags/{tag}` | Path `id`, `tag` | `200 OK` + `NoteResponse` | `401`, `404` |

### 2.3 Categorias (`/api/categories`) — Autenticado (`Bearer <JWT>`)

| Método | Rota | Request Body | Resposta | Erros |
|---|---|---|---|---|
| `GET` | `/api/categories` | — | `200 OK` + `List<CategoryResponse>` (`{ "id": Long, "name": String }`) ordenadas por `name ASC` | `401` |
| `POST` | `/api/categories` | `{ "name": String (NotBlank, <=50) }` | `201 Created` + `CategoryResponse` | `400`, `401`, `409` duplicada (case-insensitive) |
| `PUT` | `/api/categories/{id}` | `{ "name": String (NotBlank, <=50) }` | `200 OK` + `CategoryResponse` | `400`, `401`, `404`, `409` |
| `DELETE` | `/api/categories/{id}` | — | `204 No Content` | `401`, `404` |

### 2.4 Tarefas (`/api/tasks`) — Autenticado (`Bearer <JWT>`)

#### `TaskRequest` / `TaskResponse`
- `TaskRequest`: `{ "title": String (NotBlank, <=200), "relatedNoteId": Long (nullable), "date": String (nullable), "status": String (nullable, default "pendente") }`
- `TaskResponse`: `{ "id": Long, "title": String, "relatedNoteId": Long, "date": String, "status": String, "createdAt": LocalDateTime, "updatedAt": LocalDateTime }`

| Método | Rota | Request Body | Resposta | Erros |
|---|---|---|---|---|
| `GET` | `/api/tasks` | — | `200 OK` + `List<TaskResponse>` (ordenadas por `createdAt DESC`) | `401` |
| `GET` | `/api/tasks/{id}` | — | `200 OK` + `TaskResponse` | `401`, `409` (ou `404` — preservar compatibilidade) |
| `POST` | `/api/tasks` | `TaskRequest` (`@Valid`) | `201 Created` + `Location` + `TaskResponse` | `400`, `401` |
| `PUT` | `/api/tasks/{id}` | `TaskRequest` (atualização parcial de campos não-nulos/não-vazios) | `200 OK` + `TaskResponse` | `401`, `409` |
| `DELETE` | `/api/tasks/{id}` | — | `204 No Content` | `401`, `409` |

### 2.5 Novos Endpoints de Infraestrutura e Manutenção

| Método | Rota | Autenticação | Resposta | Uso |
|---|---|---|---|---|
| `GET` | `/api/health` | Pública (`permitAll`) | `200 OK`: `{ "status": "UP", "service": "notecore", "timestamp": "<ISO>" }` | Docker `HEALTHCHECK` e smoke check de deploy Vercel |
| `POST` | `/api/internal/purge-trash` | Header `Authorization: Bearer ${CRON_SECRET}` | `200 OK`: `{ "purgedCount": <int>, "executedAt": "<ISO>" }` | Vercel Cron Schedule (substitui ou complementa `@Scheduled`) |

### 2.6 Arquivos Estáticos
Servidos pelo Spring MVC (`classpath:/static/`) em `/`, `/index.html`, `/css/**`, `/js/**`, `/assets/**`, `/favicon.ico`.

---

## 3. Regras de Negócio e Comportamentos Novos

### 3.1 Validação de Notas por Tipo (Strategy Pattern)
Preservar integralmente `NoteHandlerRegistry` e os 4 handlers:
- `TEXT`: `content` obrigatório não vazio, máximo `5000` caracteres.
- `MARKDOWN`: `content` obrigatório não vazio, máximo `20000` caracteres.
- `CODE`: `content` obrigatório não vazio, máximo `30000` caracteres. Notas `CODE` não sincronizam sua `category` com o catálogo `note_categories` (a categoria de `CODE` representa a linguagem de programação, ex.: `Python`, `Java`).
- `CHECKLIST`: exige `items` não vazio (máximo `100` itens, cada `text` até `255` chars) OU `content` não vazio (interpretado linha a linha para `[x]`, `[ ]`, `- [x]`, `- [ ]`, `- `). `toResponse` formata `content` como linhas `"[x] texto"` / `"[ ] texto"` e popula `items`.

### 3.2 Snapshot de Revisão Automática (`note_revisions`)
- **Regra obrigatória:** Em `NoteService.update(Long id, NoteRequest request, Long userId)`, **após** validar que a nota existe, pertence ao usuário, que `type` não mudou, que `request` é válido e que o novo `title` não colide com outra nota — e **antes** de mutar e persistir os novos valores na coleção `notes` — o serviço **DEVE** salvar um registro em `note_revisions` com os valores **anteriores** da nota (`noteId`, `userId`, `noteType`, `title`, `category`, `author`, `tags`, `content`, `items`, `urgency`, `favorite`, `deleted`, `completed`, `savedAt = now`).

### 3.3 Registro de Auditoria (`audit_logs`)
Toda operação abaixo deve persistir um `AuditLog` com `userId`, `action`, `targetType`, `targetId`, `details` (sem segredos/senhas!) e `createdAt`:
- `REGISTER` (`USER`, `user.getId()`)
- `LOGIN_SUCCESS` (`USER`, `user.getId()`)
- `LOGIN_FAILED` (`USER`, `userId` ou `null`)
- `NOTE_CREATE`, `NOTE_UPDATE`, `NOTE_DELETE` (`NOTE`, `note.getId()`)
- `TASK_CREATE`, `TASK_UPDATE`, `TASK_DELETE` (`TASK`, `task.getId()`)
- `CATEGORY_CREATE`, `CATEGORY_RENAME`, `CATEGORY_DELETE` (`CATEGORY`, `category.getId()`)
- `TRASH_PURGE` (`SYSTEM`, `null`, `details = "purgedCount=" + count`) — registrar sempre que `POST /api/internal/purge-trash` executar ou quando `purgeExpired` remover > 0 notas.

### 3.4 Lixeira, `deletedAt` e `purgeAt`
- Ao definir `deleted = true` (transição `false -> true`): `deletedAt = now` e `purgeAt = now.plusDays(retentionDays)`.
- Ao restaurar (`deleted = false`): `deletedAt = null` e `purgeAt = null`.
- `TrashPurgeService.purgeExpired(LocalDateTime now)`:
  1. Para notas legadas com `deleted == true` e `deletedAt == null`: define `deletedAt = now` e `purgeAt = now.plusDays(retentionDays)` e salva.
  2. Busca notas com `deleted == true` cujo `purgeAt <= now` (ou `deletedAt < now.minusDays(retentionDays)`).
  3. Exclui definitivamente do repositório e retorna a quantidade removida.

### 3.5 Categorias
- Padrões iniciais: `"Financeiro"`, `"Operações"`, `"Recursos Humanos"`, `"Comercial"`, `"Jurídico"`, `"Tecnologia"`, `"Estratégia"`.
- Na primeira chamada (`!user.isCategoriesInitialized()`), cria as 7 padrão + importa categorias distintas de notas existentes do usuário com `type != CODE`, e grava `user.setCategoriesInitialized(true)`.
- `rename(id, request, userId)`: atualiza todas as notas do usuário com `type != CODE` que possuam a categoria antiga (case-insensitive) e persiste cada nota alterada no `NoteRepository` (importante no Firestore, pois não há dirty-checking automático do Hibernate!).
- `delete(id, userId)`: define `category = null` em todas as notas do usuário com `type != CODE` que possuam a categoria removida e persiste cada nota alterada no `NoteRepository`.

---

## 4. Plano e Matriz de Testes TDD

### 4.1 Estratégia de Execução de Testes
- **Perfil padrão de CI (`@ActiveProfiles("test")`):**
  - Usa exclusivamente implementações `InMemory*` dos 7 repositórios (`@Profile("test")`).
  - **Substituição de `@Transactional` nos testes:** como não há JPA/SQL, remover `@Transactional` das classes de teste (`AuthControllerTest`, `CategoryControllerTest`, `NoteControllerTest`, `NoteServiceTest`, `TaskControllerTest`) e limpar os repositórios em memória em um método `@BeforeEach` (ex.: `InMemoryStoreResetter.clearAll()`), garantindo isolamento total entre testes sem depender de rollback SQL.
  - Em `NoteServiceTest`: atualizar para criar um `User` de teste em `@BeforeEach` e passar `user.getId()` em todas as chamadas ao `NoteService` (refletindo a regra fail-closed de `userId`).
- **Suíte de Integração Opcional com Firestore Emulator (`@Tag("firestore-integration")`):**
  - Executada quando `FIRESTORE_EMULATOR_HOST` estiver ativo (ex.: `localhost:8085`).
  - Valida transações reais de `FirestoreCounterRepository`, consultas compostas e persistência em todas as 7 coleções.

### 4.2 Matriz Mínima de Casos de Teste Obrigatórios

| Suíte | Casos de Teste Verificáveis |
|---|---|
| `AuthControllerTest` | Registro 200 + `AuditLog(REGISTER)`; e-mail duplicado 409; login 200 + `AuditLog(LOGIN_SUCCESS)` + reset de tentativas; senha incorreta 409 + incremento `failedLoginAttempts`; bloqueio após 5 falhas retornando `429` na 6ª tentativa (mesmo com senha certa); desbloqueio após expiração de `lockedUntil`. |
| `NoteControllerTest` | CRUD completo (`TEXT`, `MARKDOWN`, `CHECKLIST`, `CODE`); isolamento multi-tenant (usuário B não acessa nem colide título com usuário A); `401` sem JWT; paginação `/api/notes`; `/api/notes/all` incluindo lixeira; busca `/api/notes/search`; filtro `/api/notes/filter`; tags `POST/DELETE`; headers de segurança HTTP presentes. |
| `NoteServiceTest` | Fail-closed quando `userId == null`; criação de `NoteRevision` antes de sobrescrever em `update`; preservação de `completed` quando omitido; cálculo de `deletedAt`/`purgeAt` e restauração limpando ambos; `TrashPurgeService.purgeExpired` removendo apenas expiradas (> 30 dias); registro de `AuditLog` sem vazamento de segredos. |
| `CategoryControllerTest` | Inicialização de 7 categorias padrão + importação apenas de não-`CODE`; rename e delete propagando apenas para notas não-`CODE`; unicidade case-insensitive por usuário (409); validação tamanho/branco (400); isolamento entre usuários (404); não recriação de categoria padrão removida; `401` sem JWT. |
| `TaskControllerTest` | CRUD completo de tarefas; ordenação `createdAt DESC`; isolamento entre usuários; `401` sem JWT; `AuditLog` de tarefa. |
| `InternalAndHealthTest` | `GET /api/health` -> `200` público; `POST /api/internal/purge-trash` -> `401` sem token ou token errado, `200` com `CRON_SECRET` válido executando purga e gravando `AuditLog(TRASH_PURGE)`. |
| `SecurityConfigProdTest` | Validação fail-fast com perfil `prod`: falha quando `JWT_SECRET` ausente, `< 32` bytes ou igual a padrão inseguro; falha quando credenciais Firebase ausentes; CORS não retorna `*` em `prod`; `/h2-console` inacessível (`401`/`404`). |
| `CounterRepositoryTest` | Sequência monotônica `1..N` e ausência de IDs duplicados sob concorrência (`ExecutorService` com múltiplas threads). |
