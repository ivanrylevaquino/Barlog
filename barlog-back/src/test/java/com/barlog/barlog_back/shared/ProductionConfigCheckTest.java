package com.barlog.barlog_back.shared;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProductionConfigCheckTest {

    static final String SECRET = "k3Jq9vX2mP7sT4wZ8bN1cR6yH0dF5gL2aQ9eU3iO7";
    static final String KEY = "analysis-key-0123456789";
    static final String DB = "jdbc:postgresql://aws-0-ap-northeast-2.pooler.supabase.com:5432/postgres?sslmode=require";

    @Test
    void aCompleteProductionSetupPasses() {
        assertEquals(List.of(), ProductionConfigCheck.problems(SECRET, "id.apps.googleusercontent.com", "s3", KEY, DB,
                "https://barlog.vercel.app,http://localhost:5173"));
    }

    @Test
    void developmentDefaultsAreAllReported() {
        List<String> p = ProductionConfigCheck.problems(ProductionConfigCheck.DEV_JWT_SECRET, "", "local", "",
                "jdbc:postgresql://localhost:5432/barlog", "http://localhost:5173");
        assertEquals(6, p.size(), String.join("\n", p));
        assertTrue(p.get(0).contains("JWT_SECRET"));
        assertTrue(p.stream().anyMatch(s -> s.contains("VIDEO_STORAGE must be s3")));
        assertTrue(p.stream().anyMatch(s -> s.contains("CORS_ALLOWED_ORIGIN")));
    }

    @Test
    void shortSecretsAreRejected() {
        List<String> p = ProductionConfigCheck.problems("short", "id", "s3", "short", DB, "https://barlog.vercel.app");
        assertEquals(2, p.size(), String.join("\n", p));
    }
}
