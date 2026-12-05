package org.hibernate.reactive.bugs;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Map;

import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * Schema validation of a {@code String} attribute on a PostgreSQL {@code text} column.
 * <p>
 * The table {@code book} exists twice:
 * <ul>
 *     <li>{@code text_columns.book}: all columns are {@code text}</li>
 *     <li>{@code varchar_columns.book}: all columns are {@code varchar(255)}</li>
 * </ul>
 * Each test starts a persistence unit with {@code hibernate.hbm2ddl.auto=validate}.
 * Validation runs when the factory is created.
 */
class TextColumnSchemaValidationTest {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.7");

    @BeforeAll
    static void startDatabase() throws Exception {
        POSTGRES.start();
        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("create schema text_columns");
            statement.execute("create table text_columns.book (id text primary key, title text)");
            statement.execute("create schema varchar_columns");
            statement.execute("create table varchar_columns.book (id varchar(255) primary key, title varchar(255))");
        }
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    /**
     * Fails: Hibernate Reactive reports the {@code text} column as {@code Types#NULL}.
     */
    @Test
    void reactive_textColumn() {
        assertValidationPasses("reactive", "text_columns");
    }

    /**
     * Control case: passes.
     */
    @Test
    void reactive_varcharColumn() {
        assertValidationPasses("reactive", "varchar_columns");
    }

    /**
     * Comparison: the same validation over JDBC passes, because PgJDBC reports {@code text} as {@code Types#VARCHAR}.
     */
    @Test
    void jdbc_textColumn() {
        assertValidationPasses("jdbc", "text_columns");
    }

    private static void assertValidationPasses(String persistenceUnit, String schema) {
        Map<String, Object> properties = Map.of(
                "hibernate.connection.url", POSTGRES.getJdbcUrl(),
                "hibernate.connection.username", POSTGRES.getUsername(),
                "hibernate.connection.password", POSTGRES.getPassword(),
                "hibernate.default_schema", schema
        );
        assertDoesNotThrow(() -> {
            EntityManagerFactory factory = Persistence.createEntityManagerFactory(persistenceUnit, properties);
            factory.close();
        });
    }
}
