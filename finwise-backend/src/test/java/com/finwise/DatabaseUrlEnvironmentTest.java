package com.finwise;

import com.finwise.config.DatabaseUrlEnvironment;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DatabaseUrlEnvironmentTest {

    @Test
    void convertsRenderUrlWithSchema() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("DATABASE_URL", "postgresql://app_user:p%40ss@dpg-abc-a:5432/app_db")
                .withProperty("DB_SCHEMA", "finwise");
        new DatabaseUrlEnvironment().postProcessEnvironment(env, null);
        assertEquals("jdbc:postgresql://dpg-abc-a:5432/app_db?currentSchema=finwise,public", env.getProperty("spring.datasource.url"));
        assertEquals("app_user", env.getProperty("spring.datasource.username"));
        assertEquals("p@ss", env.getProperty("spring.datasource.password"));
        assertEquals("finwise", env.getProperty("spring.flyway.default-schema"));
    }

    @Test
    void keepsExplicitDbUrl() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("DATABASE_URL", "postgres://u:p@h/db")
                .withProperty("DB_URL", "jdbc:postgresql://other/db");
        new DatabaseUrlEnvironment().postProcessEnvironment(env, null);
        assertNull(env.getProperty("spring.datasource.url"));
    }

    @Test
    void urlWithoutPortOrSchema() {
        MockEnvironment env = new MockEnvironment().withProperty("DATABASE_URL", "postgres://u:p@host.example/db?sslmode=require");
        new DatabaseUrlEnvironment().postProcessEnvironment(env, null);
        assertEquals("jdbc:postgresql://host.example/db?sslmode=require", env.getProperty("spring.datasource.url"));
    }
}
