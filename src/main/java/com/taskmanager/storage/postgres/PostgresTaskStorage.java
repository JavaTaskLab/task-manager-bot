package com.taskmanager.storage.postgres;

import com.taskmanager.model.Task;
import com.taskmanager.model.TaskStatus;
import com.taskmanager.persistence.PostgresDatabase;
import com.taskmanager.storage.TaskStorage;

import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** PostgreSQL implementation of TaskStorage. */
public final class PostgresTaskStorage implements TaskStorage {
    private static final String COLUMNS = "id, workspace_id, title, description, status, creator_id, assignee_id, " +
            "deadline, created_at, updated_at, subtask_ids, blocked_by_ids, blocks_ids, is_archived, archived_at";
    private final PostgresDatabase database;

    public PostgresTaskStorage(PostgresDatabase database) {
        this.database = database;
    }

    @Override
    public synchronized Task save(Task task) {
        if (task == null) throw new IllegalArgumentException("Задача не задана");
        LocalDateTime now = LocalDateTime.now();
        Task toSave = now.isAfter(task.updatedAt()) ? task.touchedAt(now) : task;

        String insert = "INSERT INTO tasks (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT (id) DO UPDATE SET workspace_id = EXCLUDED.workspace_id, title = EXCLUDED.title, " +
                "description = EXCLUDED.description, status = EXCLUDED.status, creator_id = EXCLUDED.creator_id, " +
                "assignee_id = EXCLUDED.assignee_id, deadline = EXCLUDED.deadline, created_at = EXCLUDED.created_at, " +
                "updated_at = EXCLUDED.updated_at, subtask_ids = EXCLUDED.subtask_ids, " +
                "blocked_by_ids = EXCLUDED.blocked_by_ids, blocks_ids = EXCLUDED.blocks_ids, " +
                "is_archived = EXCLUDED.is_archived, archived_at = EXCLUDED.archived_at";

        try (Connection connection = database.getConnection()) {
            if (toSave.id() == null) {
                String generated = "INSERT INTO tasks (workspace_id, title, description, status, creator_id, assignee_id, " +
                        "deadline, created_at, updated_at, subtask_ids, blocked_by_ids, blocks_ids, is_archived, archived_at) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id";
                try (PreparedStatement ps = connection.prepareStatement(generated)) {
                    bindWithoutId(connection, ps, toSave);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new SQLException("PostgreSQL не вернул ID задачи");
                        return toSave.withId(rs.getLong(1));
                    }
                }
            }
            try (PreparedStatement ps = connection.prepareStatement(insert)) {
                ps.setLong(1, toSave.id());
                bindWithoutId(connection, ps, toSave, 2);
                ps.executeUpdate();
                try (PreparedStatement sync = connection.prepareStatement(
                        "SELECT setval(pg_get_serial_sequence('tasks', 'id'), " +
                                "GREATEST(COALESCE((SELECT MAX(id) FROM tasks), 1), 1), " +
                                "EXISTS (SELECT 1 FROM tasks))")) {
                    sync.execute();
                }
                return toSave;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось сохранить задачу в PostgreSQL: " + e.getMessage(), e);
        }
    }

    private void bindWithoutId(Connection connection, PreparedStatement ps, Task task) throws SQLException {
        bindWithoutId(connection, ps, task, 1);
    }

    private void bindWithoutId(Connection connection, PreparedStatement ps, Task task, int start) throws SQLException {
        int i = start;
        if (task.workspaceId() == null) ps.setNull(i++, Types.BIGINT); else ps.setLong(i++, task.workspaceId());
        ps.setString(i++, task.title());
        ps.setString(i++, task.description());
        ps.setString(i++, task.status().name());
        ps.setLong(i++, task.creatorId());
        if (task.assigneeId() == null) ps.setNull(i++, Types.BIGINT); else ps.setLong(i++, task.assigneeId());
        setDateTime(ps, i++, task.deadline());
        setDateTime(ps, i++, task.createdAt());
        setDateTime(ps, i++, task.updatedAt());
        ps.setArray(i++, toArray(connection, task.subtaskIds()));
        ps.setArray(i++, toArray(connection, task.blockedByIds()));
        ps.setArray(i++, toArray(connection, task.blocksIds()));
        ps.setBoolean(i++, task.archived());
        setDateTime(ps, i, task.archivedAt());
    }

    private Array toArray(Connection connection, List<Long> values) throws SQLException {
        return connection.createArrayOf("bigint", values.toArray(Long[]::new));
    }

    private void setDateTime(PreparedStatement ps, int index, LocalDateTime value) throws SQLException {
        if (value == null) ps.setNull(index, Types.TIMESTAMP);
        else ps.setTimestamp(index, Timestamp.valueOf(value));
    }

    @Override
    public Optional<Task> findById(Long id) {
        if (id == null) return Optional.empty();
        return one("SELECT " + COLUMNS + " FROM tasks WHERE id = ?", ps -> ps.setLong(1, id));
    }

    @Override
    public List<Task> findAll() {
        return many("SELECT " + COLUMNS + " FROM tasks ORDER BY id", ps -> { });
    }

    @Override
    public List<Task> findByWorkspaceId(Long workspaceId) {
        if (workspaceId == null) return List.of();
        return many("SELECT " + COLUMNS + " FROM tasks WHERE workspace_id = ? ORDER BY id", ps -> ps.setLong(1, workspaceId));
    }

    @Override
    public List<Task> findByAssigneeId(Long userId) {
        if (userId == null) return List.of();
        return many("SELECT " + COLUMNS + " FROM tasks WHERE assignee_id = ? ORDER BY id", ps -> ps.setLong(1, userId));
    }

    @Override
    public List<Task> findByStatus(TaskStatus status) {
        if (status == null) return List.of();
        return many("SELECT " + COLUMNS + " FROM tasks WHERE status = ? ORDER BY id", ps -> ps.setString(1, status.name()));
    }

    @Override
    public List<Task> findOverdue(LocalDateTime now) {
        if (now == null) return List.of();
        return many("SELECT " + COLUMNS + " FROM tasks WHERE deadline < ? AND status <> 'DONE' ORDER BY id",
                ps -> ps.setTimestamp(1, Timestamp.valueOf(now)));
    }

    @Override
    public List<Task> findByCreatorId(Long userId) {
        if (userId == null) return List.of();
        return many("SELECT " + COLUMNS + " FROM tasks WHERE creator_id = ? ORDER BY id", ps -> ps.setLong(1, userId));
    }

    @Override
    public boolean delete(Long id) {
        if (id == null) return false;
        try (Connection connection = database.getConnection();
             PreparedStatement ps = connection.prepareStatement("DELETE FROM tasks WHERE id = ?")) {
            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось удалить задачу из PostgreSQL", e);
        }
    }

    /**
     * Permanently deletes an archived task and cleans every relationship reference in the same
     * workspace in one transaction. Other workspaces are never touched.
     */
    @Override
    public boolean deletePermanently(Long id, Long workspaceId) {
        if (id == null) return false;
        try (Connection connection = database.getConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                String cleanReferences = "UPDATE tasks SET " +
                        "subtask_ids = array_remove(subtask_ids, CAST(? AS BIGINT)), " +
                        "blocked_by_ids = array_remove(blocked_by_ids, CAST(? AS BIGINT)), " +
                        "blocks_ids = array_remove(blocks_ids, CAST(? AS BIGINT)) " +
                        "WHERE workspace_id IS NOT DISTINCT FROM ? AND id <> ?";
                try (PreparedStatement clean = connection.prepareStatement(cleanReferences)) {
                    clean.setLong(1, id);
                    clean.setLong(2, id);
                    clean.setLong(3, id);
                    if (workspaceId == null) clean.setNull(4, Types.BIGINT);
                    else clean.setLong(4, workspaceId);
                    clean.setLong(5, id);
                    clean.executeUpdate();
                }

                String deleteArchived = "DELETE FROM tasks WHERE id = ? " +
                        "AND workspace_id IS NOT DISTINCT FROM ? AND is_archived = TRUE";
                int deleted;
                try (PreparedStatement delete = connection.prepareStatement(deleteArchived)) {
                    delete.setLong(1, id);
                    if (workspaceId == null) delete.setNull(2, Types.BIGINT);
                    else delete.setLong(2, workspaceId);
                    deleted = delete.executeUpdate();
                }
                if (deleted != 1) {
                    connection.rollback();
                    return false;
                }
                connection.commit();
                return true;
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось окончательно удалить задачу из PostgreSQL", e);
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

    private Optional<Task> one(String sql, Binder binder) {
        List<Task> tasks = many(sql, binder);
        return tasks.stream().findFirst();
    }

    private List<Task> many(String sql, Binder binder) {
        List<Task> tasks = new ArrayList<>();
        try (Connection connection = database.getConnection(); PreparedStatement ps = connection.prepareStatement(sql)) {
            binder.bind(ps);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) tasks.add(map(rs));
            }
            return List.copyOf(tasks);
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось прочитать задачи из PostgreSQL", e);
        }
    }

    private Task map(ResultSet rs) throws SQLException {
        Long id = rs.getLong("id");
        long workspaceValue = rs.getLong("workspace_id");
        Long workspaceId = rs.wasNull() ? null : workspaceValue;
        long assigneeValue = rs.getLong("assignee_id");
        Long assigneeId = rs.wasNull() ? null : assigneeValue;
        return new Task(id, workspaceId, rs.getString("title"), rs.getString("description"),
                TaskStatus.valueOf(rs.getString("status")), rs.getLong("creator_id"), assigneeId,
                readDateTime(rs, "deadline"), readDateTime(rs, "created_at"), readDateTime(rs, "updated_at"),
                readLongArray(rs, "subtask_ids"), readLongArray(rs, "blocked_by_ids"), readLongArray(rs, "blocks_ids"),
                rs.getBoolean("is_archived"), readDateTime(rs, "archived_at"));
    }

    private LocalDateTime readDateTime(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toLocalDateTime();
    }

    private List<Long> readLongArray(ResultSet rs, String column) throws SQLException {
        Array array = rs.getArray(column);
        if (array == null) return List.of();
        try {
            Object[] values = (Object[]) array.getArray();
            List<Long> result = new ArrayList<>(values.length);
            for (Object value : values) result.add(((Number) value).longValue());
            return List.copyOf(result);
        } finally {
            array.free();
        }
    }

    @FunctionalInterface
    private interface Binder {
        void bind(PreparedStatement statement) throws SQLException;
    }
}
