package com.taskmanager.persistence;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/** Lightweight JDBC access and idempotent PostgreSQL schema initialization. */
public final class PostgresDatabase implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(PostgresDatabase.class);

    private final String url;
    private final String username;
    private final String password;

    public PostgresDatabase(String url, String username, String password) {
        if (url == null || !url.startsWith("jdbc:postgresql:")) {
            throw new IllegalArgumentException("db.url должен быть JDBC URL PostgreSQL");
        }
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Не задан db.user / DB_USER");
        }
        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException("Не задан db.password / DB_PASSWORD");
        }
        this.url = url.trim();
        this.username = username.trim();
        this.password = password;
        try {
            Class.forName("org.postgresql.Driver");
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("Драйвер PostgreSQL не включён в сборку", e);
        }
        initializeSchema();
        log.info("Подключение к PostgreSQL установлено: {}", sanitizeUrl(this.url));
    }

    public Connection getConnection() throws SQLException {
        return DriverManager.getConnection(url, username, password);
    }

    private void initializeSchema() {
        String schema;
        try (InputStream input = PostgresDatabase.class.getClassLoader().getResourceAsStream("db/schema.sql")) {
            if (input == null) throw new IllegalStateException("Не найден ресурс db/schema.sql");
            schema = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Не удалось прочитать схему PostgreSQL", e);
        }

        try (Connection connection = getConnection(); Statement statement = connection.createStatement()) {
            for (String command : schema.split(";")) {
                String sql = command.trim();
                if (!sql.isEmpty()) statement.execute(sql);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось инициализировать схему PostgreSQL: " + e.getMessage(), e);
        }
    }

    /** True only when the application tables contain no application data. */
    public boolean isEmpty() {
        String sql = "SELECT " +
                "(SELECT COUNT(*) FROM users) + " +
                "(SELECT COUNT(*) FROM workspaces) + " +
                "(SELECT COUNT(*) FROM tasks)";
        try (Connection connection = getConnection(); Statement statement = connection.createStatement();
             var rs = statement.executeQuery(sql)) {
            return rs.next() && rs.getLong(1) == 0L;
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось проверить содержимое PostgreSQL", e);
        }
    }


    public boolean hasFlag(String key) {
        try (Connection connection = getConnection();
             var ps = connection.prepareStatement("SELECT 1 FROM app_metadata WHERE key = ?")) {
            ps.setString(1, key);
            try (var rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось прочитать метаданные PostgreSQL", e);
        }
    }

    public void setFlag(String key, String value) {
        try (Connection connection = getConnection();
             var ps = connection.prepareStatement(
                     "INSERT INTO app_metadata (key, value, updated_at) VALUES (?, ?, CURRENT_TIMESTAMP) " +
                             "ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_at = CURRENT_TIMESTAMP")) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось записать метаданные PostgreSQL", e);
        }
    }

    private String sanitizeUrl(String jdbcUrl) {
        int query = jdbcUrl.indexOf('?');
        return query >= 0 ? jdbcUrl.substring(0, query) : jdbcUrl;
    }

    @Override
    public void close() {
        // DriverManager connections are scoped to individual operations and closed there.
    }
}
