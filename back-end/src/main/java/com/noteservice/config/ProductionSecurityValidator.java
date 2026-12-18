package com.noteservice.config;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

@Component
@Profile("prod & !demo")
public class ProductionSecurityValidator {

    private static final List<String> INSECURE_JWT_DEFAULTS = List.of(
            "notecore-super-secret-key-for-development-only-32chars",
            "notecore-super-secret-key-for-production-min-32-chars-long",
            "notecore-default-secret-key-must-be-at-least-32-chars",
            "test-secret-key-must-be-at-least-32-chars-long-for-hmac"
    );

    private static final List<String> INSECURE_SUBSTRINGS = List.of(
            "changeme",
            "default-secret",
            "example",
            "replace-me"
    );

    private final Environment environment;

    @Value("${notecore.jwt.secret:}")
    private String jwtSecret;

    @Value("${notecore.cron.secret:}")
    private String cronSecret;

    public ProductionSecurityValidator(Environment environment) {
        this.environment = environment;
    }

    @PostConstruct
    public void validate() {
        validateJwtSecret();
        validateCronSecret();
        validateFirebaseCredentials();
    }

    private void validateJwtSecret() {
        String effectiveSecret = resolveWithDefaultProperties("notecore.jwt.secret", jwtSecret);
        if (effectiveSecret == null || effectiveSecret.isBlank()) {
            throw new IllegalStateException("JWT_SECRET é obrigatório no perfil prod.");
        }
        if (effectiveSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("JWT_SECRET deve ter pelo menos 32 bytes UTF-8 no perfil prod.");
        }
        String lower = effectiveSecret.trim().toLowerCase(Locale.ROOT);
        for (String insecure : INSECURE_JWT_DEFAULTS) {
            if (lower.equals(insecure)) {
                throw new IllegalStateException("JWT_SECRET não pode usar um valor padrão inseguro em prod.");
            }
        }
        for (String token : INSECURE_SUBSTRINGS) {
            if (lower.contains(token)) {
                throw new IllegalStateException("JWT_SECRET contém padrão inseguro proibido em prod.");
            }
        }
    }

    private void validateCronSecret() {
        String effectiveCronSecret = resolveWithDefaultProperties("notecore.cron.secret", cronSecret);
        if (effectiveCronSecret == null || effectiveCronSecret.isBlank()) {
            throw new IllegalStateException("CRON_SECRET é obrigatório no perfil prod.");
        }
        if (effectiveCronSecret.getBytes(StandardCharsets.UTF_8).length < 16) {
            throw new IllegalStateException("CRON_SECRET deve ter pelo menos 16 bytes UTF-8 no perfil prod.");
        }
    }

    private String resolveWithDefaultProperties(String key, String currentValue) {
        if (currentValue != null && !currentValue.isBlank()) {
            return currentValue;
        }
        if (environment instanceof ConfigurableEnvironment configurableEnv) {
            PropertySource<?> defaultProps = configurableEnv.getPropertySources().get("defaultProperties");
            if (defaultProps != null) {
                Object val = defaultProps.getProperty(key);
                if (val != null && !val.toString().isBlank()) {
                    return val.toString();
                }
            }
        }
        return currentValue;
    }

    private void validateFirebaseCredentials() {
        String emulatorHost = resolveSetting("FIRESTORE_EMULATOR_HOST");
        if (emulatorHost != null && !emulatorHost.isBlank()) {
            throw new IllegalStateException("FIRESTORE_EMULATOR_HOST não é permitido no perfil prod.");
        }

        String rawJson = resolveSetting("FIREBASE_SERVICE_ACCOUNT_JSON");
        if (rawJson != null && !rawJson.isBlank()) {
            if (!rawJson.contains("service_account") || !rawJson.contains("private_key") || !rawJson.contains("client_email")) {
                throw new IllegalStateException("FIREBASE_SERVICE_ACCOUNT_JSON inválido em prod.");
            }
            return;
        }

        String base64Json = resolveSetting("FIREBASE_SERVICE_ACCOUNT_BASE64");
        if (base64Json != null && !base64Json.isBlank()) {
            try {
                byte[] decoded = Base64.getDecoder().decode(base64Json.trim());
                String decodedStr = new String(decoded, StandardCharsets.UTF_8);
                if (!decodedStr.contains("service_account") || !decodedStr.contains("private_key")) {
                    throw new IllegalStateException("FIREBASE_SERVICE_ACCOUNT_BASE64 inválido em prod.");
                }
                return;
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException("FIREBASE_SERVICE_ACCOUNT_BASE64 malformado em prod.", e);
            }
        }

        String credentialsPath = resolveSetting("GOOGLE_APPLICATION_CREDENTIALS");
        if (credentialsPath != null && !credentialsPath.isBlank()) {
            Path path = Path.of(credentialsPath.trim());
            if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
                throw new IllegalStateException("Arquivo GOOGLE_APPLICATION_CREDENTIALS inválido ou ilegível em prod.");
            }
            return;
        }

        throw new IllegalStateException(
                "Credenciais Firebase ausentes em prod (configure FIREBASE_SERVICE_ACCOUNT_JSON, "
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
