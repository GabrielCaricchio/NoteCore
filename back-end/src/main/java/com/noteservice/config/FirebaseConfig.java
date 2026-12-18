package com.noteservice.config;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.FirestoreOptions;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.cloud.FirestoreClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;

@Configuration
@Profile("!test & !demo")
public class FirebaseConfig {

    private final Environment environment;

    public FirebaseConfig(Environment environment) {
        this.environment = environment;
    }

    @Bean
    public Firestore firestore() {
        boolean isProd = Arrays.asList(environment.getActiveProfiles()).contains("prod");
        String emulatorHost = resolveSetting("FIRESTORE_EMULATOR_HOST");
        if (emulatorHost != null && !emulatorHost.isBlank()) {
            if (isProd) {
                throw new IllegalStateException("FIRESTORE_EMULATOR_HOST não é permitido no perfil prod.");
            }
            String projectId = resolveSetting("FIREBASE_PROJECT_ID");
            if (projectId == null || projectId.isBlank()) {
                projectId = "notecore-emulator";
            }
            return FirestoreOptions.newBuilder()
                    .setEmulatorHost(emulatorHost.trim())
                    .setProjectId(projectId.trim())
                    .build()
                    .getService();
        }

        GoogleCredentials credentials = resolveCredentials();
        FirebaseOptions.Builder optionsBuilder = FirebaseOptions.builder()
                .setCredentials(credentials);
        String projectId = resolveSetting("FIREBASE_PROJECT_ID");
        if (projectId != null && !projectId.isBlank()) {
            optionsBuilder.setProjectId(projectId.trim());
        }

        synchronized (FirebaseConfig.class) {
            boolean hasDefault = FirebaseApp.getApps().stream()
                    .anyMatch(app -> FirebaseApp.DEFAULT_APP_NAME.equals(app.getName()));
            if (!hasDefault) {
                FirebaseApp.initializeApp(optionsBuilder.build());
            }
        }
        return FirestoreClient.getFirestore();
    }

    private GoogleCredentials resolveCredentials() {
        String rawJson = resolveSetting("FIREBASE_SERVICE_ACCOUNT_JSON");
        if (rawJson != null && !rawJson.isBlank()) {
            try (InputStream in = new ByteArrayInputStream(rawJson.getBytes(StandardCharsets.UTF_8))) {
                return GoogleCredentials.fromStream(in);
            } catch (IOException e) {
                throw new IllegalStateException("Falha ao carregar FIREBASE_SERVICE_ACCOUNT_JSON.", e);
            }
        }

        String base64Json = resolveSetting("FIREBASE_SERVICE_ACCOUNT_BASE64");
        if (base64Json != null && !base64Json.isBlank()) {
            try {
                byte[] decoded = Base64.getDecoder().decode(base64Json.trim());
                try (InputStream in = new ByteArrayInputStream(decoded)) {
                    return GoogleCredentials.fromStream(in);
                }
            } catch (IllegalArgumentException | IOException e) {
                throw new IllegalStateException("Falha ao decodificar FIREBASE_SERVICE_ACCOUNT_BASE64.", e);
            }
        }

        String credentialsPath = resolveSetting("GOOGLE_APPLICATION_CREDENTIALS");
        if (credentialsPath != null && !credentialsPath.isBlank()) {
            Path path = Path.of(credentialsPath.trim());
            if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
                throw new IllegalStateException("Arquivo GOOGLE_APPLICATION_CREDENTIALS não encontrado ou ilegível.");
            }
            try (InputStream in = new FileInputStream(path.toFile())) {
                return GoogleCredentials.fromStream(in);
            } catch (IOException e) {
                throw new IllegalStateException("Falha ao ler GOOGLE_APPLICATION_CREDENTIALS.", e);
            }
        }

        throw new IllegalStateException(
                "Nenhuma credencial Firebase configurada (FIREBASE_SERVICE_ACCOUNT_JSON, "
                        + "FIREBASE_SERVICE_ACCOUNT_BASE64 ou GOOGLE_APPLICATION_CREDENTIALS).");
    }

    private String resolveSetting(String key) {
        String prop = environment.getProperty(key);
        if (prop != null && !prop.isBlank()) {
            return prop;
        }
        return System.getenv(key);
    }
}
