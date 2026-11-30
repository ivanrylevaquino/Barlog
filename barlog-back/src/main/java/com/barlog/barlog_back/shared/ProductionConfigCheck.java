package com.barlog.barlog_back.shared;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Refuses to start a deployment ({@code BARLOG_PRODUCTION=true}) that still uses local-development defaults, so a
 * forgotten environment variable fails the deploy loudly instead of running insecurely or losing videos.
 * <p>
 * It is a bean-factory post-processor so it runs before any other bean (e.g. the database connection) is created,
 * and the deploy log shows this list rather than a less helpful error further down.
 */
@Component
public class ProductionConfigCheck implements BeanFactoryPostProcessor, EnvironmentAware {

    private static final Logger log = LoggerFactory.getLogger(ProductionConfigCheck.class);

    /** The development JWT secret committed in application.properties; never valid in production. */
    static final String DEV_JWT_SECRET = "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970";

    private Environment env;

    @Override
    public void setEnvironment(Environment environment) {
        this.env = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        String jwtSecret = env.getProperty("barlog.jwt.secret");
        if (!env.getProperty("barlog.production", Boolean.class, false)) {
            if (DEV_JWT_SECRET.equals(jwtSecret)) log.warn("Using the development JWT secret. Never deploy like this.");
            return;
        }
        List<String> problems = problems(jwtSecret, env.getProperty("barlog.google.client-id"),
                env.getProperty("barlog.storage.type", "local"), env.getProperty("barlog.analysis.api-key"),
                env.getProperty("spring.datasource.url"), env.getProperty("barlog.cors.allowed-origin"));
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Unsafe production configuration:\n  - " + String.join("\n  - ", problems));
        }
        log.info("Production configuration check passed.");
    }

    static List<String> problems(String jwtSecret, String googleClientId, String storageType, String analysisApiKey,
                                 String datasourceUrl, String corsOrigin) {
        List<String> p = new ArrayList<>();
        if (jwtSecret == null || jwtSecret.length() < 32 || DEV_JWT_SECRET.equals(jwtSecret)) {
            p.add("JWT_SECRET must be a random value of at least 32 characters (not the development default).");
        }
        if (blank(googleClientId)) p.add("GOOGLE_CLIENT_ID is not set.");
        if (!"s3".equalsIgnoreCase(storageType)) {
            p.add("VIDEO_STORAGE must be s3: the server's disk is wiped on every restart, so local videos would be lost.");
        }
        if (blank(analysisApiKey) || analysisApiKey.length() < 16) {
            p.add("ANALYSIS_API_KEY must be set (16+ characters, same value as on the analysis service).");
        }
        if (blank(datasourceUrl) || datasourceUrl.contains("localhost")) p.add("DB_URL must point at the hosted database.");
        if (blank(corsOrigin) || corsOrigin.replace("http://localhost:5173", "").replace(",", "").isBlank()) {
            p.add("CORS_ALLOWED_ORIGIN must include the deployed web app's URL.");
        }
        return p;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
