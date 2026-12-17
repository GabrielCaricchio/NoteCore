# SDD 02 — Segurança, Autenticação e Hardening de Produção

- **Projeto:** NoteCore (`com.noteservice`)
- **Escopo:** Regras de segurança estrita (fail-fast, fail-closed), proteção contra força bruta, CORS centralizado, headers HTTP, autenticação JWT, proteção de cron interno, `DataInitializer` seguro e regras do Cloud Firestore (`firestore.rules`).
- **Status:** Especificação Normativa (SDD) — Fonte de Verdade para Implementação e TDD.

---

## 1. Validação Fail-Fast na Inicialização (`prod`)

Quando o perfil ativo inclui `prod` (ou em qualquer ambiente `!test` configurado para validação estrita), a aplicação **DEVE falhar imediatamente no startup** (`IllegalStateException` lançada por um validador de inicialização como `ProductionSecurityValidator` / `EnvironmentPostProcessor` / `@PostConstruct`) antes de aceitar tráfego HTTP caso qualquer pré-condição abaixo seja violada:

### 1.1 Segredo JWT (`JWT_SECRET` / `notecore.jwt.secret`)
- **Remover fallback inseguro em `application-prod.properties`**: definir `notecore.jwt.secret=${JWT_SECRET:}` (vazio por padrão, nunca um literal).
- **Regras obrigatórias em `prod`:**
  1. `notecore.jwt.secret` não pode ser `null`, vazio ou apenas espaços.
  2. O tamanho em bytes UTF-8 (`secret.getBytes(StandardCharsets.UTF_8).length`) deve ser **>= 32 bytes** (256 bits mínimos para HMAC-SHA256).
  3. O valor não pode coincidir com nenhum segredo padrão/exemplo conhecido (case-insensitive / exato):
     - `notecore-super-secret-key-for-development-only-32chars`
     - `notecore-super-secret-key-for-production-min-32-chars-long`
     - `notecore-default-secret-key-must-be-at-least-32-chars`
     - `test-secret-key-must-be-at-least-32-chars-long-for-hmac`
     - Qualquer string contendo `changeme`, `default-secret`, `example`, `replace-me`.
- Em `JwtUtil`, **remover** o valor padrão inseguro da anotação `@Value("${notecore.jwt.secret}")` ou validá-lo na inicialização para garantir que `prod` nunca suba com segredo hardcoded.

### 1.2 Credenciais Firebase / Firestore (`@Profile("!test")`)
Em `prod` (e em todo ambiente `@Profile("!test")`), a inicialização do `FirebaseConfig` deve falhar com exceção clara (`IllegalStateException`) se **nenhuma** das fontes abaixo estiver configurada e válida:
1. `FIREBASE_SERVICE_ACCOUNT_JSON` (JSON válido contendo `type: "service_account"`, `project_id`, `private_key`, `client_email`)
2. `FIREBASE_SERVICE_ACCOUNT_BASE64` (Base64 válido que decodifica para um JSON de service account válido)
3. `GOOGLE_APPLICATION_CREDENTIALS` (caminho existente e legível no filesystem)
4. `FIRESTORE_EMULATOR_HOST` (apenas para desenvolvimento/integração local com emulador; **em `prod`**, `FIRESTORE_EMULATOR_HOST` **não** deve ser aceito como substituto de credenciais reais — se definido em `prod`, recusar ou exigir explicitamente que não esteja em `prod`).

### 1.3 Segredo de Cron (`CRON_SECRET` / `notecore.cron.secret`)
- Em `prod`, `CRON_SECRET` é obrigatório (não vazio e >= 16 bytes; recomendado >= 32 bytes). Se ausente em `prod`, a aplicação deve falhar no startup (fail-fast) ou, no mínimo, rejeitar 100% das chamadas a `/api/internal/**` com `401`/`503` — especifica-se **fail-fast no startup em `prod`** quando `CRON_SECRET` estiver ausente.

---

## 2. Remoção do H2 Console e Superfícies Legadas

1. **`SecurityConfig`**: remover `.requestMatchers("/h2-console/**").permitAll()`.
2. **`application.properties`, `application-prod.properties`, `application-test.properties`**: remover todas as propriedades `spring.h2.*`, `spring.datasource.*` e `spring.jpa.*`.
3. **Frame Options**: substituir `.headers(h -> h.frameOptions(f -> f.sameOrigin()))` (que existia apenas para o H2 console) por `DENY` (ver seção 4).

---

## 3. CORS Centralizado (`ALLOWED_ORIGINS`)

1. **Remover `@CrossOrigin(origins = "*")`** de todos os controllers:
   - `AuthController`
   - `NoteController`
   - `CategoryController`
   - `TaskController`
2. **Configuração central em `SecurityConfig.corsConfigurationSource()`**:
   - Propriedades:
     - `notecore.cors.allowed-origins=${ALLOWED_ORIGINS:}`
     - `notecore.cors.allowed-origin-patterns=${ALLOWED_ORIGIN_PATTERNS:}`
   - **Comportamento em `prod`:**
     - Se `ALLOWED_ORIGINS` e `ALLOWED_ORIGIN_PATTERNS` estiverem vazios, **nenhuma origem cross-origin é liberada** (`allowedOrigins = List.of()`, operando estritamente em same-origin, já que o front-end é servido pelo próprio container).
     - Nunca usar `"*"` em `prod`.
     - Suporte a `https://*.vercel.app` ocorre **exclusivamente** se `ALLOWED_ORIGIN_PATTERNS` (ou `ALLOWED_ORIGINS`) explicitar o padrão (ex.: `ALLOWED_ORIGIN_PATTERNS=https://*.vercel.app`).
   - **Comportamento em `default` (desenvolvimento local):**
     - `application.properties` pode definir padrão local restrito: `http://localhost:8080,http://127.0.0.1:8080,http://localhost:3000,http://127.0.0.1:5500`.
   - **Métodos permitidos:** `GET`, `POST`, `PUT`, `DELETE`, `OPTIONS`.
   - **Headers permitidos:** `Authorization`, `Content-Type`, `Accept`.
   - **`allowCredentials`:** `false` (autenticação exclusivamente via header `Authorization: Bearer <token>`).

---

## 4. Headers de Segurança HTTP

Em `SecurityConfig.filterChain(HttpSecurity http)`, configurar explicitamente:

| Header | Valor Obrigatório | Observação |
|---|---|---|
| `X-Content-Type-Options` | `nosniff` | Habilitado via `headers.contentTypeOptions(Customizer.withDefaults())` |
| `X-Frame-Options` | `DENY` | Bloqueia clickjacking (`headers.frameOptions(f -> f.deny())`) |
| `Referrer-Policy` | `strict-origin-when-cross-origin` | Configurado via `headers.referrerPolicy(r -> r.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))` |
| `Content-Security-Policy` | Ver política abaixo | Compatível com `front-end/index.html`, `css/styles.css` e `js/*.js` sem quebrar funcionalidade |

### Política `Content-Security-Policy` Compatível com o Front-end Atual
Inspeção verificada em `front-end/index.html`, `front-end/css/styles.css` e `front-end/js/*.js`:
- Não há `<script>` inline nem atributos `onclick=`/`onload=` em HTML; todos os scripts são externos (`js/auth.js`, `js/api.js`, `js/data.js`, `js/i18n.js`, `js/app.js`).
- Há estilos inline (`style="..."`) em `index.html` e em templates dinâmicos de `app.js`, e `url("data:image/svg+xml,...")` em `styles.css`.
- O front-end comunica-se com a própria origem (`window.location.origin`).

Portanto, a diretiva CSP obrigatória é:
```text
default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self'; connect-src 'self'; object-src 'none'; base-uri 'self'; frame-ancestors 'none'; form-action 'self'
```
- Se em desenvolvimento local `connect-src` precisar atingir `http://localhost:8080` a partir de outra porta, pode ser parametrizado via propriedade `notecore.security.csp` tendo o valor estrito acima como padrão em `prod`.

---

## 5. Autorização Fail-Closed e Isolamento Multi-Tenant

### 5.1 Rejeição Obrigatória de `Authentication` / `userId` Nulo
- **Proibido fallback silencioso**: remover definitivamente o fallback `dev@notecore.com` de `NoteService.getUser(Long userId)` e `CategoryService.getUser(Long userId)`.
- **Nos Controllers (`NoteController`, `CategoryController`, `TaskController`):**
  - Se `auth == null || !auth.isAuthenticated() || auth.getPrincipal() == null`, ou se o principal não puder ser convertido para `Long` positivo: lançar `AuthenticationCredentialsNotFoundException` / `AccessDeniedException` (ou retornar `401 Unauthorized`), **nunca** passar `userId = null` para a camada de serviço.
- **Nos Services (`NoteService`, `CategoryService`, `TaskService`):**
  - Se `userId == null`: lançar `AccessDeniedException` (ou `AuthenticationCredentialsNotFoundException`, mapeado para HTTP `401 Unauthorized` / `403 Forbidden`).
  - Remover as sobrecargas públicas sem `userId` (`create(NoteRequest)`, `findAll()`, `findById(Long)`, etc.) ou fazê-las delegar com `null` apenas para acionar a rejeição fail-closed (recomendado: remover as sobrecargas sem `userId` para impedir uso acidental em tempo de compilação).
- **Isolamento por usuário:** Toda consulta e mutação em `notes`, `tasks`, `note_categories` e `note_revisions` deve filtrar explicitamente por `userId`. Acessar um recurso existente de outro usuário retorna `404 Not Found` (notas/categorias) ou erro de recurso não encontrado (tarefas), sem vazar existência do recurso.

### 5.2 Regras do `SecurityFilterChain`
- `SessionCreationPolicy.STATELESS`, `csrf.disable()` (API stateless com JWT em header `Authorization`, sem cookies de sessão).
- Rotas públicas (`permitAll()`):
  - `HttpMethod.OPTIONS, "/**"`
  - `"/api/auth/**"`
  - `HttpMethod.GET, "/api/health"`
  - `"/"`, `"/index.html"`, `"/css/**"`, `"/js/**"`, `"/assets/**"`, `"/favicon.ico"`, `"/static/**"`
- Rota interna de Cron (`POST /api/internal/purge-trash`):
  - **Não** depende de JWT de usuário; exige header `Authorization: Bearer <CRON_SECRET>` validado via comparação em tempo constante (`MessageDigest.isEqual`).
  - Qualquer chamada sem o header exato retorna `401 Unauthorized` com `ErrorResponse`.
- Todas as demais rotas (`/api/**` e quaisquer outras): `.authenticated()`, retornando `401 Unauthorized` (`HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)`) quando não autenticado.

### 5.3 Hardening do `JwtFilter` e `JwtUtil`
- Em `JwtFilter`:
  - Validar prefixo `Bearer ` com token não vazio.
  - Capturar qualquer exceção em `jwtUtil.isValid(token)` / `getUserId(token)` sem propagar stack trace; apenas não autenticar o `SecurityContext`.
  - Verificar `userRepository.existsById(userId)` antes de popular `UsernamePasswordAuthenticationToken`.
- Algoritmo de assinatura: HMAC-SHA256 (`HS256`) com chave derivada de `JWT_SECRET` (>= 32 bytes).

---

## 6. Proteção contra Força Bruta (Brute-Force Lockout)

Aplicada em `AuthService.login(LoginRequest)`:
- Constantes normativas:
  - `MAX_FAILED_ATTEMPTS = 5`
  - `LOCKOUT_DURATION = Duration.ofMinutes(15)`
- Fluxo de validação:
  1. Normaliza e-mail (`trim().toLowerCase(Locale.ROOT)`).
  2. Busca usuário por `emailLower`. Se não encontrado: registra `AuditLog(LOGIN_FAILED, userId=null, details="email_not_found")` (sem expor senha) e lança `BusinessRuleException("E-mail ou senha inválidos.")` (HTTP `409`, preservando contrato existente com `AuthControllerTest`).
  3. Verifica bloqueio ativo: se `user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)`:
     - Registra `AuditLog(LOGIN_FAILED, userId=user.getId(), details="account_locked")`.
     - Lança exceção mapeada para HTTP **`429 Too Many Requests`** (`AccountLockedException` -> `ErrorResponse` com status `429` e mensagem `"Conta temporariamente bloqueada devido a múltiplas tentativas inválidas. Tente novamente mais tarde."`).
  4. Verifica senha via `passwordEncoder.matches(request.password(), user.getPasswordHash())`:
     - **Se incorreta:**
       - Se o bloqueio anterior já expirou (`lockedUntil != null && !lockedUntil.isAfter(now)`), reinicia `failedLoginAttempts = 1` e limpa `lockedUntil = null`; caso contrário, incrementa `failedLoginAttempts = user.getFailedLoginAttempts() + 1`.
       - Se `failedLoginAttempts >= 5`: define `lockedUntil = now.plusMinutes(15)`.
       - Persiste usuário no repositório (`userRepository.save(user)`).
       - Registra `AuditLog(LOGIN_FAILED, userId=user.getId(), details="invalid_credentials; attempts=" + failedLoginAttempts)`.
       - Se acabou de atingir 5 falhas (`lockedUntil != null`), pode retornar `429 Too Many Requests` ou `409 Conflict` na 5ª e `429` a partir da 6ª — **regra determinística definida:** na 5ª tentativa inválida define `lockedUntil = now + 15min` e retorna `409` ("E-mail ou senha inválidos."), e toda tentativa subsequente enquanto `now < lockedUntil` retorna **`429 Too Many Requests`** mesmo se a senha estiver correta!
     - **Se correta (e não bloqueado):**
       - Zera `failedLoginAttempts = 0`, define `lockedUntil = null`, atualiza `lastLoginAt = now` e salva usuário.
       - Registra `AuditLog(LOGIN_SUCCESS, userId=user.getId(), details="login_ok")`.
       - Emite JWT e retorna `AuthResponse`.

---

## 7. `DataInitializer` Seguro (`SEED_DEMO_USER`)

- A criação do usuário demo (`ana.moura@notecore.com` / `notecore123`), suas 4 notas e 3 tarefas iniciais só deve ocorrer quando:
  - `notecore.seed.demo-user=true` (configurado via `${SEED_DEMO_USER:false}`).
- Em `application-prod.properties`: `notecore.seed.demo-user=${SEED_DEMO_USER:false}` (falso por padrão!).
- Anotar `DataInitializer` com `@Profile("!test")` **e** `@ConditionalOnProperty(name = "notecore.seed.demo-user", havingValue = "true", matchIfMissing = false)`.
- Dessa forma, nenhum usuário com senha conhecida é criado em produção acidentalmente.

---

## 8. Regras do Cloud Firestore (`firestore.rules`)

Arquivo `firestore.rules` na raiz do repositório:
```text
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /{document=**} {
      allow read, write: if false;
    }
  }
}
```
- **Justificativa:** Todo acesso ao Cloud Firestore ocorre exclusivamente no back-end Java via Firebase Admin SDK (autenticado por Service Account com privilégios IAM de servidor, que ignora regras de cliente). Negar 100% do acesso direto de clientes impede leitura ou escrita não autorizada caso a `projectId` ou configuração Firebase seja descoberta.

---

## 9. Higiene de Logs e Auditoria

- **Proibido** gravar em `audit_logs.details` ou em `Logger` (SLF4J): senhas em texto claro, `passwordHash`, tokens JWT completos, `JWT_SECRET`, `CRON_SECRET`, `FIREBASE_SERVICE_ACCOUNT_JSON`/`BASE64` ou headers `Authorization`.
- `GlobalExceptionHandler` nunca deve vazar stack traces ou detalhes internos de exceções não tratadas para o cliente JSON (`ErrorResponse` genérico para `Exception` inesperada com status `500`).

---

## 10. Critérios de Aceite (TDD)

1. **Fail-fast `JWT_SECRET` em `prod`:** Contexto Spring com `@ActiveProfiles("prod")` falha ao iniciar se `JWT_SECRET` estiver ausente, tiver `< 32` bytes ou usar qualquer valor padrão inseguro.
2. **Fail-fast Firebase em `prod`:** Contexto Spring com `@ActiveProfiles("prod")` falha ao iniciar se nenhuma credencial Firebase estiver presente.
3. **Endpoints protegidos (fail-closed):** `GET/POST/PUT/DELETE` em `/api/notes/**`, `/api/categories/**`, `/api/tasks/**` sem header `Authorization` retornam `401 Unauthorized`.
4. **Serviço fail-closed:** Chamada direta a `NoteService`, `CategoryService` ou `TaskService` com `userId == null` lança `AccessDeniedException` / exceção de autorização e **nunca** cria ou retorna dados de `dev@notecore.com`.
5. **Brute-force:** 5 tentativas de login com senha inválida bloqueiam a conta por 15 minutos; a 6ª tentativa (mesmo com senha correta) retorna `429 Too Many Requests`; após expirar os 15 minutos, login válido retorna `200 OK` e reseta `failedLoginAttempts = 0`.
6. **Headers e CORS:** Respostas HTTP incluem `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: strict-origin-when-cross-origin` e `Content-Security-Policy`; requisições preflight de origem não permitida em `prod` não recebem `Access-Control-Allow-Origin: *`.
7. **Sem H2 Console:** `GET /h2-console` retorna `401` ou `404` (nunca `200` público).
8. **Cron protegido:** `POST /api/internal/purge-trash` sem `Authorization: Bearer <CRON_SECRET>` válido retorna `401`; com segredo válido retorna `200`.
9. **`DataInitializer`:** Em `prod` sem `SEED_DEMO_USER=true`, o usuário `ana.moura@notecore.com` não é criado.
