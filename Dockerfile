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

# Configurações de porta e ambiente
ENV PORT=8080
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8080

# Inicialização com parâmetros otimizados para contêiner
ENTRYPOINT ["java", "-Djava.security.egd=file:/dev/./urandom", "-jar", "/app/notecore.jar"]
