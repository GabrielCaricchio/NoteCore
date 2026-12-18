# ==============================================================================
# NoteCore — Dockerfile Multi-Stage de Alta Performance para Produção
# ==============================================================================

# Estágio 1: Build da Aplicação
FROM eclipse-temurin:21-jdk-jammy AS builder
WORKDIR /workspace

# Copia os arquivos do back-end para compilação
COPY back-end/mvnw back-end/mvnw
COPY back-end/.mvn back-end/.mvn
COPY back-end/pom.xml back-end/pom.xml
COPY back-end/src back-end/src
# A pasta front-end/ é a fonte principal; inclua-a no JAR servido pelo Spring.
COPY front-end/ /workspace/back-end/src/main/resources/static/

WORKDIR /workspace/back-end
# O wrapper pode chegar com CRLF no contexto Docker em clones Windows, o que
# invalida o interpretador do shebang (/bin/sh\r). Normalize antes de executar.
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw clean package -DskipTests

# Estágio 2: Imagem Final Leve para Execução
FROM eclipse-temurin:21-jre-jammy
WORKDIR /app

# Cria diretório para persistência local caso execute sem banco externo
RUN mkdir -p /app/data && chmod 777 /app/data

# Copia apenas o artefato final compilado
COPY --from=builder /workspace/back-end/target/note-service-1.0.0.jar /app/notecore.jar

# Ambiente de produção. A porta NÃO é fixada aqui: quem hospeda injeta a
# variável PORT (no Render, o padrão é 10000) e a aplicação a lê em
# application-prod.properties. Não fixar PORT na imagem evita conflito com a
# porta que a plataforma espera. Para rodar localmente:
#   docker run -e PORT=8080 -p 8080:8080 <imagem>
# Perfil demo: persistência em memória, sobe sem nenhum segredo (é o deploy
# público do Render). Dados resetam a cada reinício do serviço.
# Para produção com Cloud Firestore, troque "demo" por "prod" aqui E no
# ENTRYPOINT abaixo, e configure JWT_SECRET, CRON_SECRET e a credencial
# Firebase na plataforma (README, seção 15.2). Sem isso, o perfil prod
# encerra na inicialização e a plataforma responde 502.
ENV SPRING_PROFILES_ACTIVE=demo
EXPOSE 10000

# Inicialização com parâmetros otimizados para contêiner. MaxRAMPercentage
# evita que a JVM dimensione o heap além da memória da instância (no plano
# gratuito do Render são 512 MB), o que derrubaria o processo por OOM.
# O argumento --spring.profiles.active=demo tem precedência sobre variáveis
# de ambiente da plataforma: mesmo que o serviço ainda tenha
# SPRING_PROFILES_ACTIVE=prod configurado de um deploy antigo, esta imagem
# sobe em demo e não quebra por falta de credencial Firebase.
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-Djava.security.egd=file:/dev/./urandom", "-jar", "/app/notecore.jar", "--spring.profiles.active=demo"]
