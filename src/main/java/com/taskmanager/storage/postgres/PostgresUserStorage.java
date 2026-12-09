package com.taskmanager.storage.postgres;

import com.taskmanager.model.Role;
import com.taskmanager.model.User;
import com.taskmanager.persistence.PostgresDatabase;
import com.taskmanager.storage.UserStorage;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** PostgreSQL implementation of UserStorage. VK IDs are kept as the user primary key. */
public final class PostgresUserStorage implements UserStorage {
    private final PostgresDatabase database;

    public PostgresUserStorage(PostgresDatabase database) {
        this.database = database;
    }

    @Override
    public synchronized User save(User user) {
        if (user == null) throw new IllegalArgumentException("Пользователь не задан");
        String sql;
        try (Connection connection = database.getConnection()) {
            if (user.id() == null) {
                sql = "INSERT INTO users (username, role) VALUES (?, ?) RETURNING id";
                try (PreparedStatement ps = connection.prepareStatement(sql)) {
                    ps.setString(1, user.username());
                    ps.setString(2, user.role().name());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new SQLException("PostgreSQL не вернул ID пользователя");
                        return user.withId(rs.getLong(1));
                    }
                }
            }

            sql = "INSERT INTO users (id, username, role) VALUES (?, ?, ?) " +
                    "ON CONFLICT (id) DO UPDATE SET username = EXCLUDED.username, role = EXCLUDED.role";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, user.id());
                ps.setString(2, user.username());
                ps.setString(3, user.role().name());
                ps.executeUpdate();
                try (PreparedStatement sync = connection.prepareStatement(
                        "SELECT setval(pg_get_serial_sequence('users', 'id'), " +
                                "GREATEST(COALESCE((SELECT MAX(id) FROM users), 1), 1), " +
                                "EXISTS (SELECT 1 FROM users))")) {
                    sync.execute();
                }
                return user;
            }
        } catch (SQLException e) {
            if ("23505".equals(e.getSQLState())) {
                throw new IllegalArgumentException("Пользователь с таким именем уже существует", e);
            }
            throw new IllegalStateException("Не удалось сохранить пользователя в PostgreSQL", e);
        }
    }

    @Override
    public Optional<User> findById(Long id) {
        if (id == null) return Optional.empty();
        try (Connection connection = database.getConnection();
             PreparedStatement ps = connection.prepareStatement("SELECT id, username, role FROM users WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось получить пользователя из PostgreSQL", e);
        }
    }

    @Override
    public Optional<User> findByUsername(String username) {
        if (username == null || username.isBlank()) return Optional.empty();
        try (Connection connection = database.getConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "SELECT id, username, role FROM users WHERE LOWER(username) = LOWER(?)")) {
            ps.setString(1, username.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось найти пользователя в PostgreSQL", e);
        }
    }

    @Override
    public List<User> findAll() {
        List<User> users = new ArrayList<>();
        try (Connection connection = database.getConnection();
             PreparedStatement ps = connection.prepareStatement("SELECT id, username, role FROM users ORDER BY id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) users.add(map(rs));
            return List.copyOf(users);
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось получить пользователей из PostgreSQL", e);
        }
    }

    @Override
    public boolean delete(Long id) {
        if (id == null) return false;
        try (Connection connection = database.getConnection();
             PreparedStatement ps = connection.prepareStatement("DELETE FROM users WHERE id = ?")) {
            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось удалить пользователя из PostgreSQL", e);
        }
    }

    @Override
    public void saveToFile(String filename) {
        // PostgreSQL commits each change immediately; no file snapshot is needed.
    }

    @Override
    public void loadFromFile(String filename) {
        // PostgreSQL is the source of truth when this implementation is selected.
    }

    private User map(ResultSet rs) throws SQLException {
        return new User(rs.getLong("id"), rs.getString("username"), Role.valueOf(rs.getString("role")));
    }
}
