package com.noteservice;

import com.noteservice.config.ProductionSecurityValidator;
import com.noteservice.user.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;

class SecurityConfigProdTest {

    private static final String VALID_PROD_JWT = "prod-ultra-strong-jwt-secret-key-with-more-than-32-bytes!";
    private static final String VALID_PROD_CRON = "prod-cron-secret-at-least-16-chars";

    private ApplicationContextRunner prodValidatorRunner() {
        return new ApplicationContextRunner()
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"))
                .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
                .withUserConfiguration(ProductionSecurityValidator.class);
    }

    @Test
    @DisplayName("prod: deve falhar no startup quando JWT_SECRET está ausente")
    void deveFalharQuandoJwtSecretAusenteEmProd() throws Exception {
        String saJson = generateValidServiceAccountJson();
        prodValidatorRunner()
                .withPropertyValues(
                        "notecore.jwt.secret=",
                        "notecore.cron.secret=" + VALID_PROD_CRON,
                        "FIREBASE_SERVICE_ACCOUNT_JSON=" + saJson
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertHasIllegalStateCause(context.getStartupFailure());
                });
    }

    @Test
    @DisplayName("prod: deve falhar no startup quando JWT_SECRET tem menos de 32 bytes")
    void deveFalharQuandoJwtSecretMenorQue32BytesEmProd() throws Exception {
        String saJson = generateValidServiceAccountJson();
        prodValidatorRunner()
                .withPropertyValues(
                        "notecore.jwt.secret=short-jwt-secret-only-24b",
                        "notecore.cron.secret=" + VALID_PROD_CRON,
                        "FIREBASE_SERVICE_ACCOUNT_JSON=" + saJson
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertHasIllegalStateCause(context.getStartupFailure());
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "notecore-super-secret-key-for-development-only-32chars",
            "notecore-super-secret-key-for-production-min-32-chars-long",
            "notecore-default-secret-key-must-be-at-least-32-chars",
            "test-secret-key-must-be-at-least-32-chars-long-for-hmac"
    })
    @DisplayName("prod: deve falhar no startup quando JWT_SECRET usa valor padrão inseguro")
    void deveFalharQuandoJwtSecretUsaPadraoInseguroEmProd(String insecureDefault) throws Exception {
        String saJson = generateValidServiceAccountJson();
        prodValidatorRunner()
                .withPropertyValues(
                        "notecore.jwt.secret=" + insecureDefault,
                        "notecore.cron.secret=" + VALID_PROD_CRON,
                        "FIREBASE_SERVICE_ACCOUNT_JSON=" + saJson
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertHasIllegalStateCause(context.getStartupFailure());
                });
    }

    @Test
    @DisplayName("prod: deve falhar no startup quando credenciais Firebase estão ausentes")
    void deveFalharQuandoCredenciaisFirebaseAusentesEmProd() {
        prodValidatorRunner()
                .withPropertyValues(
                        "notecore.jwt.secret=" + VALID_PROD_JWT,
                        "notecore.cron.secret=" + VALID_PROD_CRON
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertHasIllegalStateCause(context.getStartupFailure());
                });
    }

    @Test
    @DisplayName("prod: deve falhar no startup quando CRON_SECRET está ausente")
    void deveFalharQuandoCronSecretAusenteEmProd() throws Exception {
        String saJson = generateValidServiceAccountJson();
        prodValidatorRunner()
                .withPropertyValues(
                        "notecore.jwt.secret=" + VALID_PROD_JWT,
                        "notecore.cron.secret=",
                        "FIREBASE_SERVICE_ACCOUNT_JSON=" + saJson
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertHasIllegalStateCause(context.getStartupFailure());
                });
    }

    @Test
    @DisplayName("prod: deve iniciar com segredos válidos, bloquear /h2-console e não retornar CORS *")
    void deveBloquearH2ConsoleECorsWildcardEmProd() throws Exception {
        String saJson = generateValidServiceAccountJson();
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(NoteServiceApplication.class)
                .profiles("test", "prod")
                .web(WebApplicationType.SERVLET)
                .properties(
                        "server.port=0",
                        "notecore.jwt.secret=" + VALID_PROD_JWT,
                        "notecore.cron.secret=" + VALID_PROD_CRON,
                        "notecore.cors.allowed-origins=",
                        "notecore.cors.allowed-origin-patterns=",
                        "notecore.seed.demo-user=false",
                        "FIREBASE_SERVICE_ACCOUNT_JSON=" + saJson
                )
                .run()) {

            UserRepository userRepository = ctx.getBean(UserRepository.class);
            assertTrue(userRepository.findByEmailIgnoreCase("ana.moura@notecore.com").isEmpty(),
                    "Usuário demo não deve ser criado em prod com SEED_DEMO_USER=false");

            MockMvc mockMvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext) ctx)
                    .apply(SecurityMockMvcConfigurers.springSecurity())
                    .build();

            MvcResult h2Result = mockMvc.perform(get("/h2-console")).andReturn();
            int h2Status = h2Result.getResponse().getStatus();
            assertTrue(h2Status == 401 || h2Status == 404,
                    "GET /h2-console deve retornar 401 ou 404 em prod, mas retornou: " + h2Status);

            MvcResult preflight = mockMvc.perform(options("/api/notes")
                            .header("Origin", "https://evil.example.com")
                            .header("Access-Control-Request-Method", "GET"))
                    .andReturn();
            String allowOriginPreflight = preflight.getResponse().getHeader("Access-Control-Allow-Origin");
            assertNotEquals("*", allowOriginPreflight);
            assertNotEquals("https://evil.example.com", allowOriginPreflight);

            MvcResult apiGet = mockMvc.perform(get("/api/health")
                            .header("Origin", "https://evil.example.com"))
                    .andReturn();
            String allowOriginGet = apiGet.getResponse().getHeader("Access-Control-Allow-Origin");
            assertNotEquals("*", allowOriginGet);
            assertNotEquals("https://evil.example.com", allowOriginGet);
        }
    }

    private static void assertHasIllegalStateCause(Throwable t) {
        assertNotNull(t);
        Throwable current = t;
        while (current != null) {
            if (current instanceof IllegalStateException) {
                return;
            }
            current = current.getCause();
        }
        fail("Esperado IllegalStateException na cadeia de causas, mas foi: " + t);
    }

    private static String generateValidServiceAccountJson() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair pair = kpg.generateKeyPair();
        String base64Key = Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(pair.getPrivate().getEncoded());
        String pem = ("-----BEGIN PRIVATE KEY-----\n" + base64Key + "\n-----END PRIVATE KEY-----\n")
                .replace("\n", "\\n");
        return "{"
                + "\"type\":\"service_account\","
                + "\"project_id\":\"notecore-prod-test\","
                + "\"private_key_id\":\"test-key-id\","
                + "\"private_key\":\"" + pem + "\","
                + "\"client_email\":\"firebase-admin@notecore-prod-test.iam.gserviceaccount.com\","
                + "\"client_id\":\"123456789\","
                + "\"auth_uri\":\"https://accounts.google.com/o/oauth2/auth\","
                + "\"token_uri\":\"https://oauth2.googleapis.com/token\""
                + "}";
    }
}
