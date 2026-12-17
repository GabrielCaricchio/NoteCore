# SDD 04 — Containerização Docker, Vercel, Cron e Pipeline CI/CD

- **Projeto:** NoteCore (`com.noteservice`)
- **Escopo:** Empacotamento Docker multi-stage para Vercel (`Dockerfile.vercel`), roteamento e agendamento (`vercel.json`), pipeline GitHub Actions (`deploy-vercel.yml`) substituindo `deploy-pages.yml`, e contrato de variáveis de ambiente (`.env.example`).
- **Status:** Especificação Normativa (SDD) — Fonte de Verdade para Implementação e TDD.

---

## 1. Arquitetura de Implantação na Vercel

- **Modelo Monólito Modular em Contêiner Único:** O JAR Spring Boot 3.3.5 (Java 21) serve simultaneamente os arquivos estáticos de `front-end/` (embutidos em `classpath:/static/` durante o build Docker) em `/` e a API REST em `/api/**`.
- **Integridade do Front-end:** Os arquivos fonte permanecem exclusivamente em `front-end/`, sem duplicação manual nem modificação em `front-end/` ou `back-end/src/main/resources/static/` no repositório Git; a cópia ocorre apenas no estágio de build do `Dockerfile.vercel`.
- **Persistência Stateless:** O contêiner não armazena estado local em disco (nenhum volume `/app/data` ou banco H2); toda persistência reside no Google Cloud Firestore.

---

## 2. Especificação do `Dockerfile.vercel` (Raiz do Repositório)

### 2.1 Estágio 1 — Build (`builder`)
- Imagem base: `eclipse-temurin:21-jdk-jammy AS builder`
- `WORKDIR /workspace`
- Copiar apenas os arquivos necessários do back-end e front-end para maximizar cache de camadas:
  - `COPY back-end/mvnw back-end/mvnw`
  - `COPY back-end/.mvn back-end/.mvn`
  - `COPY back-end/pom.xml back-end/pom.xml`
  - `COPY back-end/src back-end/src`
  - `COPY front-end/ /workspace/back-end/src/main/resources/static/`
- Normalizar CRLF em `mvnw` e empacotar (os testes já são executados no TDD gate do CI, mas `./mvnw clean package -B -DskipTests` gera o fat JAR `target/note-service-1.0.0.jar`).

### 2.2 Estágio 2 — Runtime Seguro e Não-Root
- Imagem base: `eclipse-temurin:21-jre-alpine` (ou `eclipse-temurin:21-jre-jammy` com `curl` instalado explicitamente).
  - *Recomendação normativa:* `eclipse-temurin:21-jre-alpine` com `apk add --no-cache curl` (menor superfície de ataque e `curl` disponível para `HEALTHCHECK`).
- **Usuário não-root obrigatório:**
  - Criar grupo e usuário dedicados (ex.: `addgroup -S -g 10001 notecore && adduser -S -u 10001 -G notecore notecore`).
  - `WORKDIR /app`
  - Copiar artefato do estágio `builder`: `COPY --from=builder --chown=notecore:notecore /workspace/back-end/target/note-service-1.0.0.jar /app/notecore.jar`
  - Mudar para usuário não-root: `USER 10001:10001`
- **Porta e Perfil:**
  - `ENV PORT=80`
  - `ENV SPRING_PROFILES_ACTIVE=prod`
  - `EXPOSE 80`
  - `application.properties` / `application-prod.properties` devem usar `server.port=${PORT:80}` (em `prod`) e `${PORT:8080}` (em `default`).
- **Healthcheck Docker:**
  ```dockerfile
  HEALTHCHECK --interval=30s --timeout=5s --start-period=25s --retries=3 \
    CMD curl -fsS "http://127.0.0.1:${PORT}/api/health" >/dev/null || exit 1
  ```
- **Entrypoint com flags de contêiner Java 21:**
  ```dockerfile
  ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-Djava.security.egd=file:/dev/./urandom", "-jar", "/app/notecore.jar"]
  ```

---

## 3. Especificação do `vercel.json` (Raiz do Repositório)

O arquivo `vercel.json` deve declarar:
1. **Roteamento para o contêiner Docker (`Dockerfile.vercel`):** todas as requisições (`/`, `/css/**`, `/js/**`, `/assets/**`, `/api/**`) encaminhadas para a aplicação Spring Boot em execução no contêiner.
2. **Vercel Cron Schedule para purga da lixeira:**
   - Endpoint alvo: `POST /api/internal/purge-trash`
   - Agendamento sugerido: `"0 3 * * *"` (diariamente às 03:00 UTC).
   - Autenticação automática com `Authorization: Bearer ${CRON_SECRET}` injetada pela plataforma/agendador.
   - *Nota operacional de implementação:* Caso a infraestrutura da Vercel dispare requisições cron com método `GET` por padrão em determinadas versões de runtime, o controller interno deve aceitar `POST /api/internal/purge-trash` como contrato primário obrigatório (e pode opcionalmente mapear `@RequestMapping(value = "/api/internal/purge-trash", method = {RequestMethod.POST, RequestMethod.GET})` mantendo a mesma exigência estrita de `Authorization: Bearer ${CRON_SECRET}` para compatibilidade operacional).

Estrutura base esperada para `vercel.json` (utilizando autodetecção nativa de `Dockerfile.vercel` na Vercel e Vercel Schedules para o expurgo da lixeira):
```json
{
  "$schema": "https://openapi.vercel.sh/vercel.json",
  "schedules": {
    "purge-trash": {
      "schedule": "0 3 * * *",
      "path": "/api/internal/purge-trash",
      "requestMethod": "POST"
    }
  }
}
```
*(Nota: na Vercel, a presença de `Dockerfile.vercel` na raiz é detectada automaticamente pelo runtime de contêiner OCI com roteamento catch-all para a imagem, sem necessidade do bloco legado `@vercel/docker`. `schedules` é o recurso oficial da Vercel para agendamentos periódicos.)*

---

## 4. Pipeline CI/CD (`.github/workflows/deploy-vercel.yml`)

### 4.1 Substituição de `.github/workflows/deploy-pages.yml`
- **Remover** `.github/workflows/deploy-pages.yml` (o deploy deixa de publicar apenas `front-end` estático no GitHub Pages e passa a publicar a aplicação full-stack Docker na Vercel).

### 4.2 Gatilhos do Workflow `.github/workflows/deploy-vercel.yml`
- `push` nas branches `main` e `dev`
- `pull_request` direcionados a `main` e `dev`
- `workflow_dispatch`

### 4.3 Jobs e Gate TDD Obrigatório
1. **`test` (TDD & Build Gate — bloqueante para qualquer deploy):**
   - `runs-on: ubuntu-latest`
   - `actions/checkout@v4`
   - `actions/setup-java@v4` com `distribution: 'temurin'`, `java-version: '21'`, `cache: 'maven'`
   - Executar suíte completa de testes unitários e de integração (`@ActiveProfiles("test")`):
     ```bash
     cd back-end && chmod +x mvnw && ./mvnw -B test
     ```
   - Verificar build do contêiner Docker (garantindo que `Dockerfile.vercel` compila sem erros):
     ```bash
     docker build -f Dockerfile.vercel -t notecore:ci .
     ```
2. **`deploy-preview` (`needs: test`):**
   - Condição: `github.event_name == 'pull_request' || (github.event_name == 'push' && github.ref != 'refs/heads/main')`
   - Variáveis de ambiente no job/step (`env:`): `VERCEL_TOKEN`, `VERCEL_ORG_ID`, `VERCEL_PROJECT_ID` (nunca passar `--token` como argumento de linha de comando para evitar exposição em logs/processos).
   - Instala `vercel` CLI com versão fixada (`npm install -g vercel@69.4.0`).
   - Executa `vercel pull --yes --environment=preview`
   - Executa `vercel deploy --yes` (capturando a URL gerada e verificando `/api/health` quando pública).
3. **`deploy-production` (`needs: test`):**
   - Condição: `github.event_name == 'push' && github.ref == 'refs/heads/main'`
   - Variáveis de ambiente via `env:`: `VERCEL_TOKEN`, `VERCEL_ORG_ID`, `VERCEL_PROJECT_ID`.
   - Instala `vercel` CLI com versão fixada (`npm install -g vercel@69.4.0`).
   - Executa `vercel pull --yes --environment=production`
   - Executa `DEPLOY_URL=$(vercel deploy --prod --yes)`
   - Smoke check pós-deploy: `curl -fsS "${DEPLOY_URL}/api/health"` validando HTTP `200`.

### 4.4 Secrets Necessários no GitHub Actions
- `VERCEL_TOKEN`
- `VERCEL_ORG_ID`
- `VERCEL_PROJECT_ID`

---

## 5. Documentação de Variáveis de Ambiente (`.env.example`)

O arquivo `.env.example` na raiz do repositório deve remover todas as referências legadas a H2, PostgreSQL e MySQL (`SPRING_DATASOURCE_URL`, `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`) e documentar exclusivamente as variáveis da nova arquitetura:

| Variável | Obrigatória em `prod` | Padrão Local (`default`) | Descrição |
|---|---|---|---|
| `PORT` | Injetada pela plataforma (default `80` no Docker) | `8080` | Porta HTTP do servidor Spring Boot |
| `SPRING_PROFILES_ACTIVE` | Sim (`prod`) | `default` | Perfil ativo (`default`, `prod`, `test`) |
| `JWT_SECRET` | **Sim** (fail-fast) | Chave local dev (>= 32 bytes) | Segredo HMAC-SHA256 para assinatura JWT (>= 32 bytes UTF-8; sem fallback em `prod`) |
| `JWT_EXPIRATION_MS` | Não | `86400000` | Validade do JWT em ms (24h) |
| `FIREBASE_PROJECT_ID` | Recomendada (obrigatória com emulador) | — | ID do projeto Firebase / GCP |
| `FIREBASE_SERVICE_ACCOUNT_JSON` | Uma das 3 formas de credencial Firebase | — | JSON completo da Service Account (ou usar `BASE64` / `GOOGLE_APPLICATION_CREDENTIALS`) |
| `FIREBASE_SERVICE_ACCOUNT_BASE64` | Alternativa à JSON | — | Service Account JSON codificado em Base64 |
| `GOOGLE_APPLICATION_CREDENTIALS` | Alternativa à JSON | — | Caminho absoluto para o arquivo JSON de credenciais |
| `FIRESTORE_EMULATOR_HOST` | **Não usar em `prod`** | — | Host:porta do Firestore Emulator (ex.: `localhost:8085`) para dev/testes locais |
| `ALLOWED_ORIGINS` | Opcional (vazio = same-origin estrito) | `http://localhost:8080,...` | Lista separada por vírgula de origens CORS permitidas |
| `ALLOWED_ORIGIN_PATTERNS` | Opcional | — | Padrões de origem CORS (ex.: `https://*.vercel.app` somente se explicitado) |
| `SEED_DEMO_USER` | Não (sempre `false` em `prod`) | `false` (ou `true` apenas em dev local) | Controla criação do usuário demo `ana.moura@notecore.com` |
| `TRASH_RETENTION_DAYS` | Não | `30` | Dias de retenção na lixeira antes da purga definitiva (`notes.purgeAt`) |
| `CRON_SECRET` | **Sim** (fail-fast) | — | Segredo Bearer para autenticar `POST /api/internal/purge-trash` |

---

## 6. Critérios de Aceite (TDD & Entrega Infra)

1. **Build Docker limpo:** `docker build -f Dockerfile.vercel -t notecore:ci .` conclui com código `0`.
2. **Execução não-root:** `docker run --rm --entrypoint id notecore:ci` reporta UID/GID não-zero (`10001`).
3. **Healthcheck funcional:** Contêiner em execução responde `200 OK` em `GET /api/health` e serve `GET /` (`index.html`), `GET /js/api.js` e `GET /css/styles.css`.
4. **Gate TDD no CI:** `.github/workflows/deploy-vercel.yml` executa `./mvnw -B test` antes de qualquer job de deploy Preview/Production, e `.github/workflows/deploy-pages.yml` não existe mais.
5. **`.env.example` atualizado:** Não contém referências a H2/MySQL/PostgreSQL e documenta todas as variáveis de Firestore, Segurança e Vercel Cron.
