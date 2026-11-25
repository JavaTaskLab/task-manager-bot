package com.taskmanager.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

public class DatabaseManager {
    private final HikariDataSource dataSource;

    public DatabaseManager(String jdbcUrl, String username, String password) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(jdbcUrl);
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(10);

        this.dataSource = new HikariDataSource(config);
        initTables();
    }

    public DataSource getDataSource() {
        return dataSource;
    }

    private void initTables() {
        String createUsersTable = """
            CREATE TABLE IF NOT EXISTS users (
                id BIGSERIAL PRIMARY KEY,
                username VARCHAR(50) NOT NULL UNIQUE,
                role VARCHAR(50) NOT NULL
            );
            """;

        String createTasksTable = """
            CREATE TABLE IF NOT EXISTS tasks (
                id BIGSERIAL PRIMARY KEY,
                title VARCHAR(200) NOT NULL,
                description VARCHAR(2000),
                status VARCHAR(50) NOT NULL,
                creator_id BIGINT NOT NULL REFERENCES users(id),
                assignee_id BIGINT REFERENCES users(id),
                deadline TIMESTAMP,
                created_at TIMESTAMP NOT NULL,
                updated_at TIMESTAMP NOT NULL,
                subtask_ids BIGINT[] NOT NULL DEFAULT '{}',
                blocked_by_ids BIGINT[] NOT NULL DEFAULT '{}',
                blocks_ids BIGINT[] NOT NULL DEFAULT '{}'
            );
            """;

        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.execute(createUsersTable);
            stmt.execute(createTasksTable);
        } catch (SQLException e) {
            throw new RuntimeException("Ошибка инициализации таблиц PostgreSQL", e);
        }
    }
}
