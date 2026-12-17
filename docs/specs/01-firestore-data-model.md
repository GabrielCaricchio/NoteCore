# SDD 01 — Modelo de Dados Cloud Firestore e Camada de Persistência

- **Projeto:** NoteCore (`com.noteservice`)
- **Escopo:** Substituição integral da persistência JPA/Hibernate/SQL (H2, MySQL, PostgreSQL) por **Google Cloud Firestore** via `firebase-admin` SDK, mantendo compatibilidade 100% com o contrato REST JSON e IDs numéricos `Long` esperados por `front-end/js/api.js`.
- **Status:** Especificação Normativa (SDD) — Fonte de Verdade para Implementação e TDD.

---

## 1. Diretrizes de Migração de Persistência

### 1.1 Remoção de Dependências Relacionais e Adição do Firebase Admin SDK
Em `back-end/pom.xml`:
- **Remover** as dependências de runtime e compilação JPA/SQL:
  - `org.springframework.boot:spring-boot-starter-data-jpa`
  - `com.h2database:h2`
  - `com.mysql:mysql-connector-j`
  - `org.postgresql:postgresql`
- **Adicionar**:
  - `com.google.firebase:firebase-admin` (versão estável `9.4.1` ou superior na linha 9.x) para acesso ao Cloud Firestore.
  - `org.springframework.data:spring-data-commons` (versão gerenciada pelo `spring-boot-starter-parent` 3.3.5) para manter os tipos `Page<T>`, `Pageable`, `PageImpl<T>` e `Sort` usados por `NoteController` e `NoteService` sem depender de `spring-data-jpa`.
- **Remover anotações JPA** (`@Entity`, `@Table`, `@Id`, `@GeneratedValue`, `@Column`, `@ManyToOne`, `@ElementCollection`, `@Embeddable`, `@Inheritance`, `@DiscriminatorColumn`, `@PrePersist`, `@PreUpdate`, `JpaSpecificationExecutor`, `Specification`) das classes de domínio e repositórios, bem como a classe `com.noteservice.specification.NoteSpecification`.
- **Remover** `@Transactional` do Spring Data JPA onde não houver gerenciador transacional SQL (`AuthService`, `NoteService`, `CategoryService`, `TaskService`, `TrashPurgeService`). Atomicidade de contadores e operações compostas passa a usar `Firestore.runTransaction(...)`.

### 1.2 Configuração do Firebase e Suporte ao Firestore Emulator
Criar `com.noteservice.config.FirebaseConfig` (`@Configuration`, `@Profile("!test")`):
- Inicializa um bean `Firestore` (via `FirebaseApp` / `FirestoreClient.getFirestore()`).
- Ordem de resolução de credenciais (ver detalhes de fail-fast em [02-security-and-auth.md](./02-security-and-auth.md)):
  1. Se `FIRESTORE_EMULATOR_HOST` estiver definido e não vazio: conecta ao emulador local usando `FirestoreOptions.newBuilder().setEmulatorHost(host).setProjectId(projectId).build().getService()` (padrão `projectId`: `FIREBASE_PROJECT_ID` ou `notecore-emulator`), sem exigir chave privada.
  2. Caso contrário, resolve `GoogleCredentials` na seguinte precedência:
     - `FIREBASE_SERVICE_ACCOUNT_JSON` (JSON bruto do service account)
     - `FIREBASE_SERVICE_ACCOUNT_BASE64` (JSON codificado em Base64)
     - `GOOGLE_APPLICATION_CREDENTIALS` (caminho para arquivo JSON no filesystem)
- Em `@Profile("test")`, **nenhum** bean `Firestore` de rede é criado; os repositórios `InMemory*` são ativados automaticamente para testes unitários e de integração rápidos.

---

## 2. Abstrações de Repositório (`Repository` Interfaces)

Todos os repositórios devem ser interfaces Java puras (sem estender `JpaRepository`) com duas implementações distintas por perfil:
- **Implementação Firestore (`@Repository`, `@Profile("!test")`)**: utiliza `com.google.cloud.firestore.Firestore`.
- **Implementação In-Memory (`@Repository`, `@Profile("test")`)**: utiliza estruturas concorrentes (`ConcurrentHashMap`, `AtomicLong`), oferecendo método `clear()` para isolamento determinístico entre testes.

### 2.1 `CounterRepository` (`com.noteservice.repository.CounterRepository`)
Responsável pela geração sequencial monotônica de IDs `Long` (`1, 2, 3, ...`) para preservar compatibilidade com os IDs numéricos `Long` da API REST:
```java
public interface CounterRepository {
    long nextId(String entityName);
}
```
- `entityName` válidos: `"users"`, `"notes"`, `"tasks"`, `"note_categories"`, `"audit_logs"`, `"note_revisions"`.
- **Implementação Firestore:** executa `firestore.runTransaction(tx -> ...)` sobre o documento `counters/{entityName}`:
  - Lê o snapshot do documento dentro da transação.
  - Se não existir ou `value` for nulo, define `next = 1L`; caso contrário, `next = current + 1L`.
  - Grava `{ "value": next }` com `tx.set(docRef, Map.of("value", next))` e retorna `next`.
- **Implementação In-Memory:** `ConcurrentHashMap<String, AtomicLong>` com `computeIfAbsent(entityName, k -> new AtomicLong(0)).incrementAndGet()`.

### 2.2 `UserRepository` (`com.noteservice.user.UserRepository`)
```java
public interface UserRepository {
    User save(User user);
    Optional<User> findById(Long id);
    boolean existsById(Long id);
    Optional<User> findByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCase(String email);
}
```
- Se `user.getId() == null`, atribui `counterRepository.nextId("users")` e define `createdAt`/`updatedAt` antes de persistir em `users/{id}`.
- Consultas por e-mail normalizam o parâmetro com `email.trim().toLowerCase(Locale.ROOT)` e filtram pelo campo indexado `emailLower`.

### 2.3 `NoteRepository` (`com.noteservice.repository.NoteRepository`)
```java
public interface NoteRepository {
    Note save(Note note);
    Optional<Note> findById(Long id);
    Optional<Note> findByIdAndUserId(Long id, Long userId);
    List<Note> findByUserId(Long userId);
    List<Note> findByUserIdAndDeletedFalse(Long userId);
    Page<Note> findByUserIdAndDeletedFalse(Long userId, Pageable pageable);
    List<Note> findByUserIdAndDeletedTrue(Long userId);
    boolean existsByTitleIgnoreCaseAndUserId(String title, Long userId);
    boolean existsByTitleIgnoreCaseAndIdNotAndUserId(String title, Long id, Long userId);
    Page<Note> searchByUser(Long userId, String query, Pageable pageable);
    Page<Note> filterByUser(Long userId, NoteType type, String category, String author, String tag, Pageable pageable);
    List<String> findAllDistinctTagsByUserId(Long userId);
    List<String> findAllDistinctCategoriesByUserId(Long userId);
    List<Note> findExpiredTrash(Instant now);
    List<Note> findDeletedWithoutDeletedAt();
    void delete(Note note);
    void deleteAll(Collection<Note> notes);
}
```
- Regras de consulta:
  - `save(note)`: atribui `id = counterRepository.nextId("notes")` quando novo; atualiza `updatedAt`; mantém `titleLower`, `categoryLower`, `authorLower`; calcula `purgeAt` quando `deleted == true` (`deletedAt + retentionDays`) e limpa `purgeAt = null` quando `deleted == false`.
  - `searchByUser`: consulta notas do usuário com `deleted == false`; aplica predicado case-insensitive por substring (`contains`) em `titleLower`, `authorLower`, `categoryLower` OU em qualquer elemento de `tags`; ordena conforme `Pageable.getSort()` (default `updatedAt DESC`) e retorna `PageImpl`.
  - `filterByUser`: consulta notas do usuário com `deleted == false` (aproveitando igualdade Firestore em `noteType` / `categoryLower` / `tags array-contains` quando aplicáveis) e aplica filtro parcial case-insensitive para `author`; ordena e pagina em `PageImpl`.
  - `findExpiredTrash(Instant now)`: consulta `deleted == true` e `purgeAt <= now` (ou `deletedAt < now.minus(retentionDays)`).

### 2.4 `TaskRepository` (`com.noteservice.task.TaskRepository`)
```java
public interface TaskRepository {
    Task save(Task task);
    List<Task> findByUserIdOrderByCreatedAtDesc(Long userId);
    Optional<Task> findByIdAndUserId(Long id, Long userId);
    void delete(Task task);
}
```

### 2.5 `NoteCategoryRepository` (`com.noteservice.repository.NoteCategoryRepository`)
```java
public interface NoteCategoryRepository {
    NoteCategory save(NoteCategory category);
    List<NoteCategory> findByUserIdOrderByNameAsc(Long userId);
    Optional<NoteCategory> findByIdAndUserId(Long id, Long userId);
    Optional<NoteCategory> findByUserIdAndNameIgnoreCase(Long userId, String name);
    boolean existsByUserIdAndNameIgnoreCase(Long userId, String name);
    boolean existsByUserIdAndNameIgnoreCaseAndIdNot(Long userId, String name, Long id);
    void delete(NoteCategory category);
}
```

### 2.6 `AuditLogRepository` (`com.noteservice.repository.AuditLogRepository`)
```java
public interface AuditLogRepository {
    AuditLog save(AuditLog log);
    List<AuditLog> findByUserIdOrderByCreatedAtDesc(Long userId, int limit);
}
```

### 2.7 `NoteRevisionRepository` (`com.noteservice.repository.NoteRevisionRepository`)
```java
public interface NoteRevisionRepository {
    NoteRevision save(NoteRevision revision);
    List<NoteRevision> findByNoteIdAndUserIdOrderBySavedAtDesc(Long noteId, Long userId);
}
```

---

## 3. Esquema das Coleções Cloud Firestore

Convenções globais:
- **Document ID**: sempre `String.valueOf(id)` para coleções de entidade (`users`, `notes`, `tasks`, `note_categories`, `audit_logs`, `note_revisions`), e o nome da entidade em `counters`.
- **Timestamps**: armazenados no Firestore como `com.google.cloud.Timestamp` (UTC) e convertidos na camada de domínio/DTO para `java.time.LocalDateTime` (UTC) ou `java.time.Instant`, garantindo serialização JSON idêntica para o front-end (`"yyyy-MM-ddTHH:mm:ss..."`).
- **Campos `*Lower`**: armazenados em minúsculas (`Locale.ROOT`) para buscas exatas e ordenações case-insensitive no Firestore.

### 3.1 `counters/{entityName}`
| Campo | Tipo Firestore | Obrigatório | Descrição |
|---|---|---|---|
| `value` | `number` (Long) | Sim | Último ID numérico alocado via transação atômica |

Documentos esperados: `counters/users`, `counters/notes`, `counters/tasks`, `counters/note_categories`, `counters/audit_logs`, `counters/note_revisions`.

### 3.2 `users/{id}`
| Campo | Tipo Firestore | Obrigatório | Descrição |
|---|---|---|---|
| `id` | `number` (Long) | Sim | ID sequencial do usuário |
| `name` | `string` | Sim | Nome completo (máx. 100 chars) |
| `email` | `string` | Sim | E-mail normalizado (`trim().toLowerCase()`) (máx. 150 chars) |
| `emailLower` | `string` | Sim | E-mail em minúsculas para busca única indexada |
| `passwordHash` | `string` | Sim | Hash BCrypt da senha (nunca exposto em DTOs ou logs) |
| `categoriesInitialized` | `boolean` | Sim | Indica se o catálogo inicial de categorias já foi criado |
| `createdAt` | `timestamp` | Sim | Data/hora de criação |
| `updatedAt` | `timestamp` | Sim | Data/hora da última atualização |
| `lastLoginAt` | `timestamp` | Não | Data/hora do último login bem-sucedido |
| `failedLoginAttempts` | `number` (int) | Sim | Contador de tentativas inválidas consecutivas (padrão `0`) |
| `lockedUntil` | `timestamp` | Não | Instante até o qual o login está bloqueado após 5 falhas (`null` se desbloqueado) |

### 3.3 `notes/{id}`
| Campo | Tipo Firestore | Obrigatório | Descrição |
|---|---|---|---|
| `id` | `number` (Long) | Sim | ID sequencial da nota |
| `noteType` | `string` | Sim | Discriminador polimórfico: `TEXT`, `MARKDOWN`, `CHECKLIST`, `CODE` |
| `title` | `string` | Sim | Título da nota (máx. 120 chars) |
| `titleLower` | `string` | Sim | `title.trim().toLowerCase(Locale.ROOT)` para checagem de unicidade |
| `category` | `string` | Não | Categoria (máx. 50 chars, `null` se removida) |
| `categoryLower` | `string` | Não | `category.trim().toLowerCase(Locale.ROOT)` |
| `author` | `string` | Não | Autor da nota (máx. 100 chars) |
| `authorLower` | `string` | Não | `author.trim().toLowerCase(Locale.ROOT)` |
| `tags` | `array<string>` | Sim | Lista de tags únicas sanitizadas (`trim().toLowerCase()`), `[]` se vazia |
| `content` | `string` | Não | Conteúdo textual (`TEXT`), markdown (`MARKDOWN`) ou snippet (`CODE`); `null` para `CHECKLIST` |
| `items` | `array<map>` | Não | Para `CHECKLIST`: lista de `{ "text": string, "done": boolean }` |
| `favorite` | `boolean` | Sim | Indicador de favorito (padrão `false`) |
| `deleted` | `boolean` | Sim | Indicador de lixeira (padrão `false`) |
| `completed` | `boolean` | Sim | Indicador de conclusão da nota (padrão `false`) |
| `deletedAt` | `timestamp` | Não | Momento em que entrou na lixeira (`null` se ativa) |
| `purgeAt` | `timestamp` | Não | Timestamp futuro `deletedAt + retentionDays` usado pela política de TTL nativo e pelo cron de purga (`null` se ativa) |
| `urgency` | `string` | Sim | Nível de urgência (`alta`, `media`, `baixa`; padrão `"media"`) |
| `userId` | `number` (Long) | Sim | ID do usuário proprietário (isolamento multi-tenant) |
| `createdAt` | `timestamp` | Sim | Data/hora de criação |
| `updatedAt` | `timestamp` | Sim | Data/hora da última atualização |

### 3.4 `tasks/{id}`
| Campo | Tipo Firestore | Obrigatório | Descrição |
|---|---|---|---|
| `id` | `number` (Long) | Sim | ID sequencial da tarefa |
| `title` | `string` | Sim | Título da tarefa (máx. 200 chars) |
| `relatedNoteId` | `number` (Long) | Não | ID da nota associada (`null` se avulsa) |
| `date` | `string` | Não | Data ISO `YYYY-MM-DD` (máx. 20 chars) |
| `status` | `string` | Sim | Estado da tarefa (`pendente`, `andamento`, `concluida`; padrão `"pendente"`) |
| `userId` | `number` (Long) | Sim | ID do usuário proprietário |
| `createdAt` | `timestamp` | Sim | Data/hora de criação |
| `updatedAt` | `timestamp` | Sim | Data/hora da última atualização |

### 3.5 `note_categories/{id}`
| Campo | Tipo Firestore | Obrigatório | Descrição |
|---|---|---|---|
| `id` | `number` (Long) | Sim | ID sequencial da categoria |
| `name` | `string` | Sim | Nome de exibição (máx. 50 chars) |
| `nameLower` | `string` | Sim | `name.trim().toLowerCase(Locale.ROOT)` para unicidade por usuário |
| `userId` | `number` (Long) | Sim | ID do usuário proprietário |
| `createdAt` | `timestamp` | Sim | Data/hora de criação |
| `updatedAt` | `timestamp` | Sim | Data/hora da última atualização |

### 3.6 `audit_logs/{id}`
| Campo | Tipo Firestore | Obrigatório | Descrição |
|---|---|---|---|
| `id` | `number` (Long) | Sim | ID sequencial do evento de auditoria |
| `userId` | `number` (Long) | Não | ID do ator (`null` apenas para falha de login com e-mail inexistente) |
| `action` | `string` | Sim | Ação auditada: `LOGIN_SUCCESS`, `LOGIN_FAILED`, `REGISTER`, `NOTE_CREATE`, `NOTE_UPDATE`, `NOTE_DELETE`, `TASK_CREATE`, `TASK_UPDATE`, `TASK_DELETE`, `CATEGORY_CREATE`, `CATEGORY_RENAME`, `CATEGORY_DELETE`, `TRASH_PURGE` |
| `targetType` | `string` | Sim | Tipo do alvo: `USER`, `NOTE`, `TASK`, `CATEGORY`, `SYSTEM` |
| `targetId` | `number` (Long) | Não | ID do recurso afetado |
| `details` | `string` | Não | Metadados sanitizados (ex.: título/tipo/contagem). **Proibido** registrar senhas, hashes, tokens JWT ou segredos |
| `createdAt` | `timestamp` | Sim | Data/hora do evento |

### 3.7 `note_revisions/{id}`
Snapshot automático do estado anterior da nota, gravado **antes** de sobrescrever a nota em `NoteService.update(...)`:
| Campo | Tipo Firestore | Obrigatório | Descrição |
|---|---|---|---|
| `id` | `number` (Long) | Sim | ID sequencial da revisão |
| `noteId` | `number` (Long) | Sim | ID da nota original |
| `userId` | `number` (Long) | Sim | ID do usuário proprietário |
| `noteType` | `string` | Sim | Tipo imutável da nota (`TEXT`, `MARKDOWN`, `CHECKLIST`, `CODE`) |
| `title` | `string` | Sim | Título anterior à atualização |
| `category` | `string` | Não | Categoria anterior |
| `author` | `string` | Não | Autor anterior |
| `tags` | `array<string>` | Sim | Tags anteriores |
| `content` | `string` | Não | Conteúdo anterior (`TEXT`, `MARKDOWN`, `CODE`) |
| `items` | `array<map>` | Não | Itens anteriores (`CHECKLIST`) |
| `urgency` | `string` | Sim | Urgência anterior |
| `favorite` | `boolean` | Sim | Estado de favorito anterior |
| `deleted` | `boolean` | Sim | Estado de lixeira anterior |
| `completed` | `boolean` | Sim | Estado de conclusão anterior |
| `savedAt` | `timestamp` | Sim | Instante em que o snapshot foi salvo |

---

## 4. Índices Compostos (`firestore.indexes.json`) e Política de TTL

### 4.1 `firestore.indexes.json` (na raiz do projeto)
Todos os índices compostos necessários para evitar `FAILED_PRECONDITION` no Firestore em produção:
```json
{
  "indexes": [
    {
      "collectionGroup": "notes",
      "queryScope": "COLLECTION",
      "fields": [
        { "fieldPath": "userId", "order": "ASCENDING" },
        { "fieldPath": "deleted", "order": "ASCENDING" },
        { "fieldPath": "createdAt", "order": "DESCENDING" }
      ]
    },
    {
      "collectionGroup": "notes",
      "queryScope": "COLLECTION",
      "fields": [
        { "fieldPath": "userId", "order": "ASCENDING" },
        { "fieldPath": "deleted", "order": "ASCENDING" },
        { "fieldPath": "updatedAt", "order": "DESCENDING" }
      ]
    },
    {
      "collectionGroup": "notes",
      "queryScope": "COLLECTION",
      "fields": [
        { "fieldPath": "userId", "order": "ASCENDING" },
        { "fieldPath": "titleLower", "order": "ASCENDING" }
      ]
    },
    {
      "collectionGroup": "notes",
      "queryScope": "COLLECTION",
      "fields": [
        { "fieldPath": "userId", "order": "ASCENDING" },
        { "fieldPath": "deleted", "order": "ASCENDING" },
        { "fieldPath": "noteType", "order": "ASCENDING" }
      ]
    },
    {
      "collectionGroup": "notes",
      "queryScope": "COLLECTION",
      "fields": [
        { "fieldPath": "userId", "order": "ASCENDING" },
        { "fieldPath": "deleted", "order": "ASCENDING" },
        { "fieldPath": "categoryLower", "order": "ASCENDING" }
      ]
    },
    {
      "collectionGroup": "notes",
      "queryScope": "COLLECTION",
      "fields": [
        { "fieldPath": "userId", "order": "ASCENDING" },
        { "fieldPath": "deleted", "order": "ASCENDING" },
        { "fieldPath": "tags", "arrayConfig": "CONTAINS" }
      ]
    },
    {
      "collectionGroup": "notes",
      "queryScope": "COLLECTION",
      "fields": [
        { "fieldPath": "deleted", "order": "ASCENDING" },
        { "fieldPath": "purgeAt", "order": "ASCENDING" }
      ]
    },
    {
      "collectionGroup": "notes",
      "queryScope": "COLLECTION",
      "fields": [
        { "fieldPath": "deleted", "order": "ASCENDING" },
        { "fieldPath": "deletedAt", "order": "ASCENDING" }
      ]
    },
    {
      "collectionGroup": "tasks",
      "queryScope": "COLLECTION",
      "fields": [
        { "fieldPath": "userId", "order": "ASCENDING" },
        { "fieldPath": "createdAt", "order": "DESCENDING" }
      ]
    },
    {
      "collectionGroup": "note_categories",
      "queryScope": "COLLECTION",
      "fields": [
        { "fieldPath": "userId", "order": "ASCENDING" },
        { "fieldPath": "nameLower", "order": "ASCENDING" }
      ]
    },
    {
      "collectionGroup": "note_categories",
      "queryScope": "COLLECTION",
      "fields": [
        { "fieldPath": "userId", "order": "ASCENDING" },
        { "fieldPath": "name", "order": "ASCENDING" }
      ]
    },
    {
      "collectionGroup": "audit_logs",
      "queryScope": "COLLECTION",
      "fields": [
        { "fieldPath": "userId", "order": "ASCENDING" },
        { "fieldPath": "createdAt", "order": "DESCENDING" }
      ]
    },
    {
      "collectionGroup": "note_revisions",
      "queryScope": "COLLECTION",
      "fields": [
        { "fieldPath": "noteId", "order": "ASCENDING" },
        { "fieldPath": "userId", "order": "ASCENDING" },
        { "fieldPath": "savedAt", "order": "DESCENDING" }
      ]
    }
  ],
  "fieldOverrides": [
    {
      "collectionGroup": "notes",
      "fieldPath": "purgeAt",
      "ttl": true,
      "indexes": [
        { "order": "ASCENDING", "queryScope": "COLLECTION" }
      ]
    }
  ]
}
```

### 4.2 Política de TTL Nativo em `notes.purgeAt`
- **Definição**: Quando uma nota passa de `deleted = false` para `deleted = true`, `deletedAt` recebe `now` e `purgeAt` recebe `now.plus(retentionDays, ChronoUnit.DAYS)` (padrão `30` dias via `notecore.trash.retention-days`).
- **Restauração**: Quando `deleted` volta para `false`, tanto `deletedAt` quanto `purgeAt` são definidos como `null` (removendo o documento da elegibilidade de TTL do Firestore).
- **Ativação de Infraestrutura**: O campo `purgeAt` da coleção `notes` possui política TTL habilitada (`"ttl": true` em `firestore.indexes.json` e via `gcloud firestore fields ttls update purgeAt --collection-group=notes --enable-ttl`), atuando em conjunto com o endpoint `POST /api/internal/purge-trash` para exclusão determinística e auditoria (`TRASH_PURGE`).

---

## 5. Critérios de Aceite (TDD)

1. **Dependências limpas**: `back-end/pom.xml` não contém `spring-boot-starter-data-jpa`, `h2`, `mysql-connector-j` ou `postgresql`; o build `./mvnw test` compila e executa sem banco SQL em memória.
2. **Contadores atômicos**: `CounterRepository.nextId("notes")` gera IDs `1, 2, 3...` estritamente crescentes e sem colisão sob concorrência (teste com múltiplas threads).
3. **Polimorfismo preservado**: Criação e leitura de `TEXT`, `MARKDOWN`, `CHECKLIST` e `CODE` preservam `noteType`, `content`, `items` e todos os campos de `NoteResponse`.
4. **Revisões automáticas**: Toda chamada bem-sucedida a `NoteService.update(id, req, userId)` grava um documento em `note_revisions` contendo o estado **anterior** da nota (título, conteúdo/itens, categoria, tags, flags) antes da gravação da nova versão.
5. **Auditoria obrigatória**: Operações de criação/atualização/exclusão de notas, tarefas, categorias, login/registro e purga da lixeira gravam registros em `audit_logs` com `action`, `targetType`, `targetId` e `createdAt`.
6. **Ciclo de lixeira e `purgeAt`**: Mover nota para lixeira preenche `deletedAt` e `purgeAt = deletedAt + retentionDays`; restaurar limpa ambos para `null`; `TrashPurgeService.purgeExpired(now)` exclui notas vencidas e preserva notas recentes (< 30 dias) e ativas.
7. **Paridade com Firestore Emulator**: Quando `FIRESTORE_EMULATOR_HOST` está configurado, os repositórios `@Profile("!test")` gravam e consultam documentos reais no emulador usando os mesmos critérios e índices definidos nesta especificação.
