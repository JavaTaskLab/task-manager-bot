package com.taskmanager.storage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.taskmanager.model.Task;
import com.taskmanager.model.TaskStatus;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class InMemoryTaskStorage implements TaskStorage {

    private final Map<Long, Task> tasks = new ConcurrentHashMap<>();
    private final AtomicLong idGenerator = new AtomicLong(1);
    private final ObjectMapper objectMapper;
    private final Path persistenceFile;

    public InMemoryTaskStorage() { this(null); }

    /** При заданном пути сохраняет каждое изменение атомарно в JSON. */
    public InMemoryTaskStorage(Path persistenceFile) {
        this.persistenceFile = persistenceFile;
        this.objectMapper = new ObjectMapper();
        this.objectMapper.registerModule(new JavaTimeModule());
    }

    @Override
    public synchronized Task save(Task task) {
        Task toSave = task;

        if (toSave.id() == null) {
            toSave = toSave.withId(idGenerator.getAndIncrement());
        } else if (toSave.id() >= idGenerator.get()) {
            idGenerator.set(toSave.id() + 1);
        }

        LocalDateTime now = LocalDateTime.now();
        if (now.isAfter(toSave.updatedAt())) {
            toSave = toSave.touchedAt(now);
        }

        tasks.put(toSave.id(), toSave);
        persistIfConfigured();
        return toSave;
    }

    @Override
    public Optional<Task> findById(Long id) {
        if (id == null) return Optional.empty();
        return Optional.ofNullable(tasks.get(id));
    }

    @Override
    public List<Task> findAll() {
        return List.copyOf(tasks.values());
    }

    @Override
    public List<Task> findByWorkspaceId(Long workspaceId) {
        if (workspaceId == null) return List.of();
        return tasks.values().stream()
                .filter(t -> workspaceId.equals(t.workspaceId()))
                .sorted(Comparator.comparing(Task::id))
                .toList();
    }

    @Override
    public List<Task> findByAssigneeId(Long userId) {
        if (userId == null) return List.of();
        return tasks.values().stream()
                .filter(t -> userId.equals(t.assigneeId()))
                .collect(Collectors.toList());
    }

    @Override
    public List<Task> findByStatus(TaskStatus status) {
        if (status == null) return List.of();
        return tasks.values().stream()
                .filter(t -> status == t.status())
                .collect(Collectors.toList());
    }

    @Override
    public List<Task> findOverdue(LocalDateTime now) {
        if (now == null) return List.of();
        return tasks.values().stream()
                .filter(t -> t.isOverdue(now))
                .collect(Collectors.toList());
    }

    @Override
    public List<Task> findByCreatorId(Long userId) {
        if (userId == null) return List.of();
        return tasks.values().stream()
                .filter(t -> userId.equals(t.creatorId()))
                .collect(Collectors.toList());
    }

    @Override
    public synchronized boolean delete(Long id) {
        if (id == null) return false;
        boolean removed = tasks.remove(id) != null;
        if (removed) persistIfConfigured();
        return removed;
    }

    @Override
    public synchronized boolean deletePermanently(Long id, Long workspaceId) {
        if (id == null) return false;
        Task target = tasks.get(id);
        if (target == null || !target.archived() || !Objects.equals(target.workspaceId(), workspaceId)) {
            return false;
        }

        // The task model stores relationships as ID arrays. Remove references in the same workspace
        // before deleting the row so parent/child and dependency lists never contain dangling IDs.
        List<Task> scopedTasks = new ArrayList<>(tasks.values());
        for (Task current : scopedTasks) {
            if (Objects.equals(current.id(), id) || !Objects.equals(current.workspaceId(), workspaceId)) continue;
            Task updated = current;
            if (updated.subtaskIds().contains(id)) updated = updated.removeSubtask(id);
            if (updated.blockedByIds().contains(id)) updated = updated.removeBlockedBy(id);
            if (updated.blocksIds().contains(id)) updated = updated.removeBlocks(id);
            if (updated != current) save(updated);
        }
        return delete(id);
    }

    @Override
    public synchronized void saveToFile(String filename) {
        writeSnapshot(Path.of(filename));
    }

    private synchronized void persistIfConfigured() {
        if (persistenceFile != null) writeSnapshot(persistenceFile);
    }

    private void writeSnapshot(Path target) {
        try {
            Path parent = target.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Path temp = target.resolveSibling(target.getFileName() + ".tmp");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), tasks.values());
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException ignored) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new RuntimeException("Не удалось сохранить задачи: " + target, e);
        }
    }

    @Override
    public void loadFromFile(String filename) {
        File file = new File(filename);
        if (!file.exists()) {
            return;
        }
        try {
            Task[] loaded = objectMapper.readValue(file, Task[].class);
            for (Task task : loaded) {
                tasks.put(task.id(), task);
                if (task.id() >= idGenerator.get()) {
                    idGenerator.set(task.id() + 1);
                }
            }
        } catch (IOException e) {
            throw new RuntimeException("Не удалось загрузить задачи: " + filename, e);
        }
    }

    public synchronized void clear() {
        tasks.clear();
        idGenerator.set(1);
        persistIfConfigured();
    }

    public int size() {
        return tasks.size();
    }
}