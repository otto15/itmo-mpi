package com.drakkar.erp.integration;

import com.drakkar.erp.access.AccessApi;
import com.drakkar.erp.access.AuthenticatedUser;
import com.drakkar.erp.demo.DemoResetService;
import com.drakkar.erp.dto.ApiModels;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;

@SpringBootTest
@AutoConfigureMockMvc
abstract class PostgresIntegrationTest {
    private static final String EXTERNAL_DATABASE_URL = System.getenv("TEST_DATABASE_URL");
    private static final PostgreSQLContainer<?> POSTGRES;

    static {
        if (EXTERNAL_DATABASE_URL == null || EXTERNAL_DATABASE_URL.isBlank()) {
            POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
            POSTGRES.start();
        } else {
            POSTGRES = null;
        }
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> POSTGRES == null
                ? EXTERNAL_DATABASE_URL : POSTGRES.getJdbcUrl());
        registry.add("spring.datasource.username", () -> POSTGRES == null
                ? System.getenv().getOrDefault("TEST_DATABASE_USER", "drakkar") : POSTGRES.getUsername());
        registry.add("spring.datasource.password", () -> POSTGRES == null
                ? System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "drakkar") : POSTGRES.getPassword());
        registry.add("spring.datasource.hikari.initialization-fail-timeout", () -> "30000");
        registry.add("spring.datasource.hikari.connection-timeout", () -> "30000");
        registry.add("drakkar.provisioning-key", () -> "test-provisioning-key");
        registry.add("drakkar.reservations.ttl", () -> "PT1M");
        registry.add("drakkar.reservations.sweep-ms", () -> "3600000");
        registry.add("drakkar.events.dispatch-ms", () -> "3600000");
    }

    @Autowired AccessApi auth;
    @Autowired DemoResetService reset;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mockMvc;

    @BeforeEach
    void restoreFixture() {
        reset.reset();
    }

    AuthenticatedUser login(String username, String password) {
        return auth.authenticate(token(username, password));
    }

    String token(String username, String password) {
        return auth.login(new ApiModels.LoginRequest(username, password)).token();
    }

    String bearer(String username, String password) {
        return "Bearer " + token(username, password);
    }

    int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }
}
