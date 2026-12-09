package com.taskmanager.storage;

import com.taskmanager.model.Task;
import com.taskmanager.model.TaskStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Хранилище задач.
 * <p>
 * Не зависит от логики диалога (ТЗ п.1).
 */
public interface TaskStorage {

    /**
     * Сохраняет задачу. Если id == null — присваивает новый.
     * Обновляет {@code updatedAt}.
     *
     * @return сохранённая задача (с присвоенным id)
     */
    Task save(Task task);

    Optional<Task> findById(Long id);

    List<Task> findAll();

    /** Archived tasks in one workspace; default implementation works for any storage. */
    default List<Task> findArchivedByWorkspaceId(Long workspaceId) {
        if (workspaceId == null) return List.of();
        return findByWorkspaceId(workspaceId).stream().filter(Task::archived).toList();
    }

    /** Задачи только одного рабочего пространства. */
    default List<Task> findByWorkspaceId(Long workspaceId) {
        if (workspaceId == null) return List.of();
        return findAll().stream()
                .filter(task -> workspaceId.equals(task.workspaceId()))
                .toList();
    }

    List<Task> findByAssigneeId(Long userId);

    List<Task> findByStatus(TaskStatus status);

    List<Task> findOverdue(LocalDateTime now);

    List<Task> findByCreatorId(Long userId);

    boolean delete(Long id);

    /** Physically deletes an archived task and removes all references to it within the same workspace. */
    boolean deletePermanently(Long id, Long workspaceId);

    void saveToFile(String filename);

    void loadFromFile(String filename);
}