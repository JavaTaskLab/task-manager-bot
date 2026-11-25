package com.taskmanager.storage;

import com.taskmanager.model.Role;
import com.taskmanager.model.User;

import javax.sql.DataSource;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class PostgresUserStorage implements UserStorage {
    private final DataSource dataSource;

    public PostgresUserStorage(DataSource dataSource) {
        this.dataSource = dataSource;
    }

        @Override
    public User save(User user) {
        if (user == null) {
            throw new IllegalArgumentException("User не может быть null");
        }

        if (user.id() == null) {
            String sql = "INSERT INTO users (username, role) VALUES (?, ?) RETURNING id";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, user.username());
                ps.setString(2, user.role().name());

                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return user.withId(rs.getLong("id"));
                    }
                    throw new SQLException("Не удалось получить сгенерированный id пользователя");
                }
            } catch (SQLException e) {
                throw new RuntimeException("Ошибка при создании пользователя в БД", e);
            }
        } else {
            // Если VK ID уже передан — вставляем с этим ID или обновляем, если он уже есть в БД
            String sql = """
                INSERT INTO users (id, username, role) VALUES (?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET username = EXCLUDED.username, role = EXCLUDED.role
                """;
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setLong(1, user.id());
                ps.setString(2, user.username());
                ps.setString(3, user.role().name());
                ps.executeUpdate();
                return user;
            } catch (SQLException e) {
                throw new RuntimeException("Ошибка при сохранении пользователя с ID " + user.id(), e);
            }
        }
    }


    @Override
    public Optional<User> findById(Long id) {
        if (id == null) return Optional.empty();
        String sql = "SELECT id, username, role FROM users WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
                return Optional.empty();
            }
        } catch (SQLException e) {
            throw new RuntimeException("Ошибка поиска пользователя по id: " + id, e);
        }
    }

    @Override
    public Optional<User> findByUsername(String username) {
        if (username == null) return Optional.empty();
        String sql = "SELECT id, username, role FROM users WHERE LOWER(username) = LOWER(?)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
                return Optional.empty();
            }
        } catch (SQLException e) {
            throw new RuntimeException("Ошибка поиска пользователя по username: " + username, e);
        }
    }

    @Override
    public List<User> findAll() {
        String sql = "SELECT id, username, role FROM users ORDER BY id";
        List<User> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(mapRow(rs));
            }
            return result;
        } catch (SQLException e) {
            throw new RuntimeException("Ошибка получения списка пользователей", e);
        }
    }

    @Override
    public boolean delete(Long id) {
        if (id == null) return false;
        String sql = "DELETE FROM users WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new RuntimeException("Ошибка удаления пользователя id: " + id, e);
        }
    }

    @Override
    public void saveToFile(String filename) {
        // Не требуется при работе с PostgreSQL
    }

    @Override
    public void loadFromFile(String filename) {
        // Не требуется при работе с PostgreSQL
    }

    private User mapRow(ResultSet rs) throws SQLException {
        return new User(
                rs.getLong("id"),
                rs.getString("username"),
                Role.valueOf(rs.getString("role"))
        );
    }
}
