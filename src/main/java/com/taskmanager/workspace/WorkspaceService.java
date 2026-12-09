package com.taskmanager.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskmanager.persistence.PostgresDatabase;
import com.taskmanager.model.Role;
import com.taskmanager.model.Workspace;
import com.taskmanager.model.WorkspaceMember;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Управляет личными/групповыми пространствами и членством.
 * Поддерживает JSON для локального режима и PostgreSQL для Docker/production.
 */
public class WorkspaceService {
    private final AtomicLong ids = new AtomicLong(1);
    private final Map<Long, Workspace> byPeer = new ConcurrentHashMap<>();
    private final Map<Long, Workspace> byId = new ConcurrentHashMap<>();
    private final Map<Long, Map<Long, WorkspaceMember>> members = new ConcurrentHashMap<>();
    private final Map<Long, java.util.Set<Long>> inactiveMembers = new ConcurrentHashMap<>();
    private final ObjectMapper mapper = new ObjectMapper();
    private final Path file;
    private final PostgresDatabase database;

    public WorkspaceService() {
        this((Path) null);
    }

    public WorkspaceService(Path file) {
        this.file = file;
        this.database = null;
        load();
    }

    /** Uses PostgreSQL as the persistent store for workspaces and memberships. */
    public WorkspaceService(PostgresDatabase database) {
        this.file = null;
        this.database = java.util.Objects.requireNonNull(database, "database");
        load();
    }

    /** peerId в личном диалоге равен VK ID пользователя; в беседе — chat peer ID. */
    public synchronized Workspace getOrCreate(long peerId, long ownerId, boolean group) {
        Workspace existing = byPeer.get(peerId);
        if (existing != null) return existing;

        Workspace created = new Workspace(ids.getAndIncrement(),
                group ? "VK беседа " + peerId : "Личное пространство",
                peerId, group ? Workspace.Type.GROUP : Workspace.Type.PERSONAL, ownerId);
        byPeer.put(peerId, created);
        byId.put(created.id(), created);
        Map<Long, WorkspaceMember> spaceMembers = new ConcurrentHashMap<>();
        spaceMembers.put(ownerId, new WorkspaceMember(created.id(), ownerId, Role.MANAGER));
        members.put(created.id(), spaceMembers);
        persist();
        return created;
    }

    /** Автоматически регистрирует участника беседы; новые участники получают EXECUTOR. */
    public synchronized WorkspaceMember ensureMember(Workspace workspace, long userId) {
        Map<Long, WorkspaceMember> spaceMembers = members.get(workspace.id());
        if (spaceMembers == null) throw new IllegalArgumentException("Рабочее пространство не найдено");
        WorkspaceMember current = spaceMembers.get(userId);
        if (current != null) return current;
        if (inactiveMembers.getOrDefault(workspace.id(), java.util.Set.of()).contains(userId)) return null;
        WorkspaceMember created = new WorkspaceMember(workspace.id(), userId,
                workspace.ownerId().equals(userId) ? Role.MANAGER : Role.EXECUTOR);
        spaceMembers.put(userId, created);
        persist();
        return created;
    }

    /** Системные администраторы из BOT_ADMINS получают MANAGER в текущем пространстве. */
    public synchronized WorkspaceMember ensureManager(Workspace workspace, long userId) {
        WorkspaceMember current = ensureMember(workspace, userId);
        if (current == null || current.role() == Role.MANAGER) return current;
        WorkspaceMember promoted = new WorkspaceMember(
                    workspace.id(),
                    userId,
                    Role.MANAGER,
                    current.displayName()
            );
        members.get(workspace.id()).put(userId, promoted);
        persist();
        return promoted;
    }

    public WorkspaceMember member(long workspaceId, long userId) {
        Map<Long, WorkspaceMember> map = members.get(workspaceId);
        return map == null ? null : map.get(userId);
    }

    public List<WorkspaceMember> members(long workspaceId) {
        Map<Long, WorkspaceMember> map = members.get(workspaceId);
        if (map == null) return List.of();
        return map.values().stream().sorted(Comparator.comparing(WorkspaceMember::userId)).toList();
    }

    public Workspace findById(long workspaceId) {
        return byId.get(workspaceId);
    }

    public Workspace findByPeerId(long peerId) {
        return byPeer.get(peerId);
    }

    public synchronized WorkspaceMember addMember(long workspaceId, long actorId, long targetId, Role role) {
        requireManager(workspaceId, actorId);
        Workspace workspace = requireWorkspace(workspaceId);
        if (workspace.ownerId().equals(targetId)) return member(workspaceId, targetId);
        Map<Long, WorkspaceMember> map = members.get(workspaceId);
        WorkspaceMember current = map.get(targetId);
        if (current != null) return current;
        inactiveMembers.computeIfAbsent(workspaceId, ignored -> ConcurrentHashMap.newKeySet()).remove(targetId);
        WorkspaceMember created = new WorkspaceMember(workspaceId, targetId, role == null ? Role.EXECUTOR : role);
        map.put(targetId, created);
        persist();
        return created;
    }

    /** Sets a workspace-local display name. Members may rename themselves; managers may rename others. */
    public synchronized WorkspaceMember renameMember(long workspaceId, long actorId, long targetId, String displayName) {
        String normalized = displayName == null ? null : displayName.strip();
        if (normalized == null || normalized.isEmpty()) {
            throw new IllegalArgumentException("Отображаемое имя не может быть пустым");
        }
        if (normalized.length() > 80) {
            throw new IllegalArgumentException("Отображаемое имя не может быть длиннее 80 символов");
        }
        WorkspaceMember actor = member(workspaceId, actorId);
        if (actor == null) throw new IllegalArgumentException("Вы не состоите в этом пространстве");
        if (actorId != targetId && actor.role() != Role.MANAGER) {
            throw new IllegalArgumentException("Переименовывать других участников может только менеджер");
        }
        Map<Long, WorkspaceMember> map = members.get(workspaceId);
        WorkspaceMember current = map == null ? null : map.get(targetId);
        if (current == null) throw new IllegalArgumentException("Пользователь не состоит в этом пространстве");
        WorkspaceMember updated = new WorkspaceMember(workspaceId, targetId, current.role(), normalized);
        map.put(targetId, updated);
        persist();
        return updated;
    }

    public synchronized WorkspaceMember setRole(long workspaceId, long actorId, long targetId, Role role) {
        requireManager(workspaceId, actorId);
        if (role == null) throw new IllegalArgumentException("Роль не задана");
        Workspace workspace = requireWorkspace(workspaceId);
        if (workspace.ownerId().equals(targetId)) throw new IllegalArgumentException("Нельзя изменить роль владельца пространства");
        Map<Long, WorkspaceMember> map = members.get(workspaceId);
        WorkspaceMember current = map.get(targetId);
        if (current == null) throw new IllegalArgumentException("Пользователь не состоит в этом пространстве");
        WorkspaceMember updated = new WorkspaceMember(
                    workspaceId,
                    targetId,
                    role,
                    current.displayName()
                );
        map.put(targetId, updated);
        persist();
        return updated;
    }

    public synchronized void removeMember(long workspaceId, long actorId, long targetId) {
        requireManager(workspaceId, actorId);
        Workspace workspace = requireWorkspace(workspaceId);
        if (workspace.ownerId().equals(targetId)) throw new IllegalArgumentException("Нельзя удалить владельца пространства");
        Map<Long, WorkspaceMember> map = members.get(workspaceId);
        if (map.remove(targetId) == null) throw new IllegalArgumentException("Пользователь не состоит в этом пространстве");
        inactiveMembers.computeIfAbsent(workspaceId, ignored -> ConcurrentHashMap.newKeySet()).add(targetId);
        persist();
    }

    public synchronized void leave(long workspaceId, long userId) {
        Workspace workspace = requireWorkspace(workspaceId);
        if (workspace.ownerId().equals(userId)) {
            throw new IllegalArgumentException("Владелец не может покинуть пространство. Сначала передайте владение.");
        }
        Map<Long, WorkspaceMember> map = members.get(workspaceId);
        if (map == null || map.remove(userId) == null) throw new IllegalArgumentException("Вы не состоите в этом пространстве");
        inactiveMembers.computeIfAbsent(workspaceId, ignored -> ConcurrentHashMap.newKeySet()).add(userId);
        persist();
    }

    public boolean isMember(long workspaceId, long userId) {
        return member(workspaceId, userId) != null;
    }

    private void requireManager(long workspaceId, long actorId) {
        WorkspaceMember actor = member(workspaceId, actorId);
        if (actor == null || actor.role() != Role.MANAGER) {
            throw new IllegalArgumentException("Только менеджер пространства может управлять участниками и ролями");
        }
    }

    private Workspace requireWorkspace(long workspaceId) {
        Workspace workspace = byId.get(workspaceId);
        if (workspace == null) throw new IllegalArgumentException("Рабочее пространство не найдено");
        return workspace;
    }

    public record InactiveMember(Long workspaceId, Long userId) { }
    public record Snapshot(List<Workspace> workspaces, List<WorkspaceMember> members,
                           List<InactiveMember> inactiveMembers) { }

    public synchronized Snapshot snapshot() {
        List<Workspace> workspaces = new ArrayList<>(byId.values());
        List<WorkspaceMember> allMembers = members.values().stream().flatMap(m -> m.values().stream()).toList();
        List<InactiveMember> inactive = inactiveMembers.entrySet().stream()
                .flatMap(entry -> entry.getValue().stream()
                        .map(userId -> new InactiveMember(entry.getKey(), userId))).toList();
        return new Snapshot(workspaces, allMembers, inactive);
    }

    /** Restores a snapshot from the legacy JSON store into the selected store. */
    public synchronized void restoreSnapshot(Snapshot snapshot) {
        byPeer.clear();
        byId.clear();
        members.clear();
        inactiveMembers.clear();
        ids.set(1);
        if (snapshot != null && snapshot.workspaces() != null) {
            for (Workspace workspace : snapshot.workspaces()) {
                byPeer.put(workspace.vkPeerId(), workspace);
                byId.put(workspace.id(), workspace);
                ids.set(Math.max(ids.get(), workspace.id() + 1));
                members.put(workspace.id(), new ConcurrentHashMap<>());
            }
        }
        if (snapshot != null && snapshot.members() != null) {
            for (WorkspaceMember member : snapshot.members()) {
                members.computeIfAbsent(member.workspaceId(), ignored -> new ConcurrentHashMap<>())
                        .put(member.userId(), member);
            }
        }
        if (snapshot != null && snapshot.inactiveMembers() != null) {
            for (InactiveMember inactive : snapshot.inactiveMembers()) {
                inactiveMembers.computeIfAbsent(inactive.workspaceId(), ignored -> ConcurrentHashMap.newKeySet())
                        .add(inactive.userId());
            }
        }
        persist();
    }

    private synchronized void persist() {
        if (database != null) {
            persistToDatabase();
            return;
        }
        if (file == null) return;
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            mapper.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), snapshot());
            try {
                Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException ignored) {
                Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Не удалось сохранить рабочие пространства: " + file, e);
        }
    }

    private void persistToDatabase() {
        try (Connection connection = database.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO workspaces (id, name, vk_peer_id, type, owner_id) VALUES (?, ?, ?, ?, ?) " +
                                "ON CONFLICT (id) DO UPDATE SET name = EXCLUDED.name, vk_peer_id = EXCLUDED.vk_peer_id, " +
                                "type = EXCLUDED.type, owner_id = EXCLUDED.owner_id")) {
                    for (Workspace workspace : byId.values()) {
                        ps.setLong(1, workspace.id());
                        ps.setString(2, workspace.name());
                        ps.setLong(3, workspace.vkPeerId());
                        ps.setString(4, workspace.type().name());
                        ps.setLong(5, workspace.ownerId());
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                try (PreparedStatement ps = connection.prepareStatement("DELETE FROM workspace_members")) {
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO workspace_members (workspace_id, user_id, role, display_name) VALUES (?, ?, ?, ?)")) {
                    for (Map<Long, WorkspaceMember> map : members.values()) {
                        for (WorkspaceMember member : map.values()) {
                            ps.setLong(1, member.workspaceId());
                            ps.setLong(2, member.userId());
                            ps.setString(3, member.role().name());
                            ps.setString(4, member.displayName());
                            ps.addBatch();
                        }
                    }
                    ps.executeBatch();
                }
                try (PreparedStatement ps = connection.prepareStatement("DELETE FROM workspace_inactive_members")) {
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO workspace_inactive_members (workspace_id, user_id) VALUES (?, ?)")) {
                    for (Map.Entry<Long, java.util.Set<Long>> entry : inactiveMembers.entrySet()) {
                        for (Long userId : entry.getValue()) {
                            ps.setLong(1, entry.getKey());
                            ps.setLong(2, userId);
                            ps.addBatch();
                        }
                    }
                    ps.executeBatch();
                }
                connection.commit();
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось сохранить рабочие пространства в PostgreSQL", e);
        }
    }

    private synchronized void load() {
        if (database != null) {
            loadFromDatabase();
            return;
        }
        if (file == null || !Files.exists(file)) return;
        try {
            Snapshot snapshot = mapper.readValue(file.toFile(), Snapshot.class);
            if (snapshot.workspaces() != null) {
                for (Workspace workspace : snapshot.workspaces()) {
                    byPeer.put(workspace.vkPeerId(), workspace);
                    byId.put(workspace.id(), workspace);
                    ids.set(Math.max(ids.get(), workspace.id() + 1));
                    members.put(workspace.id(), new ConcurrentHashMap<>());
                }
            }
            if (snapshot.members() != null) {
                for (WorkspaceMember member : snapshot.members()) {
                    members.computeIfAbsent(member.workspaceId(), ignored -> new ConcurrentHashMap<>())
                            .put(member.userId(), member);
                }
            }
            if (snapshot.inactiveMembers() != null) {
                for (InactiveMember inactive : snapshot.inactiveMembers()) {
                    inactiveMembers.computeIfAbsent(inactive.workspaceId(), ignored -> ConcurrentHashMap.newKeySet())
                            .add(inactive.userId());
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Не удалось загрузить рабочие пространства: " + file, e);
        }
    }

    private void loadFromDatabase() {
        try (Connection connection = database.getConnection()) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT id, name, vk_peer_id, type, owner_id FROM workspaces ORDER BY id");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Workspace workspace = new Workspace(rs.getLong("id"), rs.getString("name"),
                            rs.getLong("vk_peer_id"), Workspace.Type.valueOf(rs.getString("type")),
                            rs.getLong("owner_id"));
                    byPeer.put(workspace.vkPeerId(), workspace);
                    byId.put(workspace.id(), workspace);
                    members.putIfAbsent(workspace.id(), new ConcurrentHashMap<>());
                    ids.set(Math.max(ids.get(), workspace.id() + 1));
                }
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT workspace_id, user_id, role, display_name FROM workspace_members");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    WorkspaceMember member = new WorkspaceMember(rs.getLong("workspace_id"),
                            rs.getLong("user_id"), Role.valueOf(rs.getString("role")), rs.getString("display_name"));
                    members.computeIfAbsent(member.workspaceId(), ignored -> new ConcurrentHashMap<>())
                            .put(member.userId(), member);
                }
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT workspace_id, user_id FROM workspace_inactive_members");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    inactiveMembers.computeIfAbsent(rs.getLong("workspace_id"),
                            ignored -> ConcurrentHashMap.newKeySet()).add(rs.getLong("user_id"));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось загрузить рабочие пространства из PostgreSQL", e);
        }
    }
}
