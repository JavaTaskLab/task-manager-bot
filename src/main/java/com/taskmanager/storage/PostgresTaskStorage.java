package com.taskmanager.storage;

import com.taskmanager.model.Task;
import com.taskmanager.model.TaskStatus;

import javax.sql.DataSource;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

public class PostgresTaskStorage implements TaskStorage {
    private final DataSource dataSource;

    public PostgresTaskStorage(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public Task save(Task task) {
        if (task == null) {
            throw new IllegalArgumentException("Task не может быть null");
        }

        if (task.id() == null) {
            String sql = """
                INSERT INTO tasks (
                    title, description, status, creator_id, assignee_id,
                    deadline, created_at, updated_at,
                    subtask_ids, blocked_by_ids, blocks_ids
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """;
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                fillStatement(conn, ps, task);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return task.withId(rs.getLong("id"));
                    }
                    throw new SQLException("Не удалось получить сгенерированный id задачи");
                }
            } catch (SQLException e) {
                throw new RuntimeException("Ошибка создания задачи в БД", e);
            }
        } else {
            String sql = """
                UPDATE tasks SET
                    title = ?, description = ?, status = ?, creator_id = ?, assignee_id = ?,
                    deadline = ?, created_at = ?, updated_at = ?,
                    subtask_ids = ?, blocked_by_ids = ?, blocks_ids = ?
                WHERE id = ?
                """;
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                fillStatement(conn, ps, task);
                ps.setLong(12, task.id());
                ps.executeUpdate();
                return task;
            } catch (SQLException e) {
                throw new RuntimeException("Ошибка обновления задачи в БД", e);
            }
        }
    }

    @Override
    public Optional<Task> findById(Long id) {
        if (id == null) return Optional.empty();
        String sql = "SELECT * FROM tasks WHERE id = ?";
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
            throw new RuntimeException("Ошибка поиска задачи по id: " + id, e);
        }
    }

    @Override
    public List<Task> findAll() {
        return queryList("SELECT * FROM tasks ORDER BY id", ps -> {});
    }

    @Override
    public List<Task> findByAssigneeId(Long userId) {
        if (userId == null) return List.of();
        return queryList("SELECT * FROM tasks WHERE assignee_id = ? ORDER BY id",
                ps -> ps.setLong(1, userId));
    }

    @Override
    public List<Task> findByStatus(TaskStatus status) {
        if (status == null) return List.of();
        return queryList("SELECT * FROM tasks WHERE status = ? ORDER BY id",
                ps -> ps.setString(1, status.name()));
    }

    @Override
    public List<Task> findOverdue(LocalDateTime now) {
        if (now == null) return List.of();
        return queryList("SELECT * FROM tasks WHERE deadline IS NOT NULL AND deadline < ? AND status != 'DONE' ORDER BY deadline",
                ps -> ps.setTimestamp(1, Timestamp.valueOf(now)));
    }

    @Override
    public List<Task> findByCreatorId(Long userId) {
        if (userId == null) return List.of();
        return queryList("SELECT * FROM tasks WHERE creator_id = ? ORDER BY id",
                ps -> ps.setLong(1, userId));
    }

    @Override
    public boolean delete(Long id) {
        if (id == null) return false;
        String sql = "DELETE FROM tasks WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new RuntimeException("Ошибка удаления задачи id: " + id, e);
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

    private void fillStatement(Connection conn, PreparedStatement ps, Task task) throws SQLException {
        ps.setString(1, task.title());
        ps.setString(2, task.description());
        ps.setString(3, task.status().name());
        ps.setLong(4, task.creatorId());

        if (task.assigneeId() != null) {
            ps.setLong(5, task.assigneeId());
        } else {
            ps.setNull(5, Types.BIGINT);
        }

        if (task.deadline() != null) {
            ps.setTimestamp(6, Timestamp.valueOf(task.deadline()));
        } else {
            ps.setNull(6, Types.TIMESTAMP);
        }

        ps.setTimestamp(7, Timestamp.valueOf(task.createdAt()));
        ps.setTimestamp(8, Timestamp.valueOf(task.updatedAt()));
        ps.setArray(9, toSqlArray(conn, task.subtaskIds()));
        ps.setArray(10, toSqlArray(conn, task.blockedByIds()));
        ps.setArray(11, toSqlArray(conn, task.blocksIds()));
    }

    private Array toSqlArray(Connection conn, List<Long> list) throws SQLException {
        Long[] arr = (list == null) ? new Long[0] : list.toArray(new Long[0]);
        return conn.createArrayOf("bigint", arr);
    }


    private List<Long> fromSqlArray(Array sqlArray) throws SQLException {
        if (sqlArray == null) return List.of();
        Long[] arr = (Long[]) sqlArray.getArray();
        return arr == null ? List.of() : Arrays.asList(arr);
    }

    private Task mapRow(ResultSet rs) throws SQLException {
        Long assigneeId = rs.getObject("assignee_id", Long.class);
        Timestamp deadlineTs = rs.getTimestamp("deadline");

        return new Task(
                rs.getLong("id"),
                rs.getString("title"),
                rs.getString("description"),
                TaskStatus.valueOf(rs.getString("status")),
                rs.getLong("creator_id"),
                assigneeId,
                deadlineTs != null ? deadlineTs.toLocalDateTime() : null,
                rs.getTimestamp("created_at").toLocalDateTime(),
                rs.getTimestamp("updated_at").toLocalDateTime(),
                fromSqlArray(rs.getArray("subtask_ids")),
                fromSqlArray(rs.getArray("blocked_by_ids")),
                fromSqlArray(rs.getArray("blocks_ids"))
        );
    }

    @FunctionalInterface
    private interface StatementBinder {
        void bind(PreparedStatement ps) throws SQLException;
    }

    private List<Task> queryList(String sql, StatementBinder binder) {
        List<Task> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            binder.bind(ps);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapRow(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new RuntimeException("Ошибка выборки задач из БД", e);
        }
    }
}
