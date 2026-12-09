package com.taskmanager.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;


public record Task(
        Long id,
        Long workspaceId,
        String title,
        String description,
        TaskStatus status,
        Long creatorId,
        Long assigneeId,
        LocalDateTime deadline,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<Long> subtaskIds,
        List<Long> blockedByIds,
        List<Long> blocksIds,
        boolean archived,
        LocalDateTime archivedAt
) {
    public static final int MAX_TITLE_LENGTH = 200;
    public static final int MAX_DESCRIPTION_LENGTH = 2000;


    /**
     * @throws IllegalArgumentException если title null/пустой/длиннее {@value MAX_TITLE_LENGTH},
     *                                  description длиннее {@value MAX_DESCRIPTION_LENGTH},
     *                                  creatorId == null,
     *                                  id <= 0,
     *                                  updatedAt < createdAt
     */
    /** Compatibility constructor for the previous canonical shape with workspaceId. */
    public Task(Long id, Long workspaceId, String title, String description, TaskStatus status,
                Long creatorId, Long assigneeId, LocalDateTime deadline,
                LocalDateTime createdAt, LocalDateTime updatedAt,
                List<Long> subtaskIds, List<Long> blockedByIds, List<Long> blocksIds) {
        this(id, workspaceId, title, description, status, creatorId, assigneeId, deadline,
                createdAt, updatedAt, subtaskIds, blockedByIds, blocksIds, false, null);
    }

    /** Compatibility constructor for legacy tasks without workspaceId. */
    public Task(Long id, String title, String description, TaskStatus status,
                Long creatorId, Long assigneeId, LocalDateTime deadline,
                LocalDateTime createdAt, LocalDateTime updatedAt,
                List<Long> subtaskIds, List<Long> blockedByIds, List<Long> blocksIds) {
        this(id, null, title, description, status, creatorId, assigneeId, deadline,
                createdAt, updatedAt, subtaskIds, blockedByIds, blocksIds, false, null);
    }

    public Task {
        if (workspaceId != null && workspaceId <= 0) {
            throw new IllegalArgumentException("workspaceId должен быть положительным");
        }
        if (title == null) {
            throw new IllegalArgumentException("Название задачи не может быть null");
        }
        String trimmedTitle = title.strip();
        if (trimmedTitle.isEmpty()) {
            throw new IllegalArgumentException("Название задачи не может быть пустым");
        }
        if (trimmedTitle.length() > MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException(
                "Название задачи не может быть длиннее " + MAX_TITLE_LENGTH + " символов");
        }
        title = trimmedTitle;

        if (description != null) {
            String trimmedDesc = description.strip();
            if (trimmedDesc.length() > MAX_DESCRIPTION_LENGTH) {
                throw new IllegalArgumentException(
                    "Описание не может быть длиннее " + MAX_DESCRIPTION_LENGTH + " символов");
            }
            description = trimmedDesc.isEmpty() ? null : trimmedDesc;
        }

        if (creatorId == null) {
            throw new IllegalArgumentException("creatorId не может быть null");
        }

        if (id != null && id <= 0) {
            throw new IllegalArgumentException("ID должен быть положительным");
        }

        if (status == null) {
            status = TaskStatus.BACKLOG;
        }
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
        if (updatedAt == null) {
            updatedAt = createdAt;
        }

        if (updatedAt.isBefore(createdAt)) {
            throw new IllegalArgumentException("updatedAt не может быть раньше createdAt");
        }

        subtaskIds = safeCopy(subtaskIds, "subtaskIds");
        blockedByIds = safeCopy(blockedByIds, "blockedByIds");
        blocksIds = safeCopy(blocksIds, "blocksIds");
        if (archived && archivedAt == null) archivedAt = LocalDateTime.now();
        if (!archived) archivedAt = null;
    }

    private static List<Long> safeCopy(List<Long> src, String fieldName) {
    if (src == null) {
        return List.of();
    }
    if (src.stream().anyMatch(Objects::isNull)) {
        throw new IllegalArgumentException(fieldName + " не может содержать null");
    }
    return List.copyOf(src);
}

    /**
     * Создаёт новую задачу (id = null, будет присвоен storage).
     * updatedAt = createdAt.
     *
     * @throws IllegalArgumentException если title null/пустой/длиннее {@value MAX_TITLE_LENGTH},
     *                                  creatorId == null
     */
    public static Task create(String title, Long creatorId) {
        return create(title, null, creatorId);
    }

    /**
     * Создаёт новую задачу с описанием.
     *
     * @throws IllegalArgumentException если title null/пустой/длиннее {@value MAX_TITLE_LENGTH},
     *                                  description длиннее {@value MAX_DESCRIPTION_LENGTH},
     *                                  creatorId == null
     */
    public static Task create(String title, String description, Long creatorId) {
        LocalDateTime now = LocalDateTime.now();
        return new Task(
                null, null, title, description, TaskStatus.BACKLOG,
                creatorId, null, null,
                now, now,
                List.of(), List.of(), List.of(), false, null
        );
    }

    /** Привязывает новую задачу к рабочему пространству один раз. */
    public Task withWorkspaceId(Long newWorkspaceId) {
        if (newWorkspaceId == null || newWorkspaceId <= 0) {
            throw new IllegalArgumentException("workspaceId должен быть положительным");
        }
        if (workspaceId != null && !workspaceId.equals(newWorkspaceId)) {
            throw new IllegalStateException("Нельзя переносить задачу между пространствами");
        }
        return new Task(id, newWorkspaceId, title, description, status, creatorId, assigneeId,
                deadline, createdAt, updatedAt, subtaskIds, blockedByIds, blocksIds, archived, archivedAt);
    }

    /**
     * ⚠️ Использовать ТОЛЬКО из storage.save() при первом сохранении.
     * После присвоения id — НЕ менять.
     *
     * @throws IllegalStateException    если id уже присвоен
     * @throws IllegalArgumentException если newId == null или newId <= 0
     */
    public Task withId(Long newId) {
        if (this.id != null) {
            throw new IllegalStateException("id уже присвоен и не может быть изменён");
        }
        if (newId == null) {
            throw new IllegalArgumentException("newId не может быть null");
        }
        if (newId <= 0) {
            throw new IllegalArgumentException("newId должен быть положительным");
        }
        return new Task(newId, workspaceId, title, description, status, creatorId,
                assigneeId, deadline, createdAt, updatedAt,
                subtaskIds, blockedByIds, blocksIds, archived, archivedAt);
    }

    /**
     * @throws IllegalArgumentException если newTitle null/пустой/длиннее {@value MAX_TITLE_LENGTH}
     */
    public Task withTitle(String newTitle) {
        return new Task(id, workspaceId, newTitle, description, status, creatorId,
                assigneeId, deadline, createdAt, updatedAt,
                subtaskIds, blockedByIds, blocksIds, archived, archivedAt);
    }

    /**
     * @param newDescription может быть null (очистить описание)
     * @throws IllegalArgumentException если newDescription длиннее {@value MAX_DESCRIPTION_LENGTH}
     */
    public Task withDescription(String newDescription) {
        return new Task(id, workspaceId, title, newDescription, status, creatorId,
                assigneeId, deadline, createdAt, updatedAt,
                subtaskIds, blockedByIds, blocksIds, archived, archivedAt);
    }

    /**
     * @throws IllegalArgumentException если newStatus == null
     */
    public Task withStatus(TaskStatus newStatus) {
        if (newStatus == null) {
            throw new IllegalArgumentException("Статус не может быть null");
        }
        return new Task(id, workspaceId, title, description, newStatus, creatorId,
                assigneeId, deadline, createdAt, updatedAt,
                subtaskIds, blockedByIds, blocksIds, archived, archivedAt);
    }

    /**
     * @param newAssigneeId может быть null (снять исполнителя)
     */
    public Task withAssigneeId(Long newAssigneeId) {
        return new Task(id, workspaceId, title, description, status, creatorId,
                newAssigneeId, deadline, createdAt, updatedAt,
                subtaskIds, blockedByIds, blocksIds, archived, archivedAt);
    }

    /**
     * @param newDeadline может быть null (снять дедлайн)
     */
    public Task withDeadline(LocalDateTime newDeadline) {
        return new Task(id, workspaceId, title, description, status, creatorId,
                assigneeId, newDeadline, createdAt, updatedAt,
                subtaskIds, blockedByIds, blocksIds, archived, archivedAt);
    }

    /**
     *
     * @param now текущее время
     * @throws IllegalArgumentException если now == null,
     *                                  now < createdAt,
     *                                  или now <= updatedAt
     */
    public Task touchedAt(LocalDateTime now) {
        if (now == null) {
            throw new IllegalArgumentException("now не может быть null");
        }
        if (now.isBefore(createdAt)) {
            throw new IllegalArgumentException("updatedAt не может быть раньше createdAt");
        }
        if (!now.isAfter(updatedAt)) {
            throw new IllegalArgumentException("updatedAt должен быть строго позже предыдущего");
        }
        return new Task(id, workspaceId, title, description, status, creatorId,
                assigneeId, deadline, createdAt, now,
                subtaskIds, blockedByIds, blocksIds, archived, archivedAt);
    }

    /** Soft-delete: keeps the task and its relations for later recovery. */
    public Task archive(LocalDateTime when) {
        if (archived) return this;
        LocalDateTime timestamp = when == null ? LocalDateTime.now() : when;
        return new Task(id, workspaceId, title, description, status, creatorId, assigneeId,
                deadline, createdAt, updatedAt, subtaskIds, blockedByIds, blocksIds, true, timestamp);
    }

    /** Restores a previously archived task. */
    public Task restore() {
        if (!archived) return this;
        return new Task(id, workspaceId, title, description, status, creatorId, assigneeId,
                deadline, createdAt, updatedAt, subtaskIds, blockedByIds, blocksIds, false, null);
    }

    private Task withSubtaskIds(List<Long> newSubtaskIds) {
        return new Task(id, workspaceId, title, description, status, creatorId,
                assigneeId, deadline, createdAt, updatedAt,
                newSubtaskIds, blockedByIds, blocksIds, archived, archivedAt);
    }

    private Task withBlockedByIds(List<Long> newBlockedByIds) {
        return new Task(id, workspaceId, title, description, status, creatorId,
                assigneeId, deadline, createdAt, updatedAt,
                subtaskIds, newBlockedByIds, blocksIds, archived, archivedAt);
    }

    private Task withBlocksIds(List<Long> newBlocksIds) {
        return new Task(id, workspaceId, title, description, status, creatorId,
                assigneeId, deadline, createdAt, updatedAt,
                subtaskIds, blockedByIds, newBlocksIds, archived, archivedAt);
    }

    /**
     * @throws IllegalArgumentException если subtaskId == null или == id
     */
    public Task addSubtask(Long subtaskId) {
        if (Objects.equals(id, subtaskId)) {
            throw new IllegalArgumentException("Задача не может быть подзадачей самой себя");
        }
        return withSubtaskIds(addToList(subtaskIds, subtaskId, "subtaskId"));
    }

    /**
     * @throws IllegalArgumentException если subtaskId == null
     */
    public Task removeSubtask(Long subtaskId) {
        if (subtaskId == null) {
            throw new IllegalArgumentException("subtaskId не может быть null");
        }
        return withSubtaskIds(removeFromList(subtaskIds, subtaskId, "subtaskId"));
    }

    /**
     * @throws IllegalArgumentException если blockingId == null или == id
     */
    public Task addBlockedBy(Long blockingId) {
        if (Objects.equals(id, blockingId)) {
            throw new IllegalArgumentException("Задача не может блокировать саму себя");
        }
        return withBlockedByIds(addToList(blockedByIds, blockingId, "blockingId"));
    }

    /**
     * @throws IllegalArgumentException если blockingId == null
     */
    public Task removeBlockedBy(Long blockingId) {
        if (blockingId == null) {
            throw new IllegalArgumentException("blockingId не может быть null");
        }
        return withBlockedByIds(removeFromList(blockedByIds, blockingId, "blockingId"));
    }

    /**
     * @throws IllegalArgumentException если blockedId == null или == id
     */
    public Task addBlocks(Long blockedId) {
        if (Objects.equals(id, blockedId)) {
            throw new IllegalArgumentException("Задача не может блокировать саму себя");
        }
        return withBlocksIds(addToList(blocksIds, blockedId, "blockedId"));
    }

    /**
     * @throws IllegalArgumentException если blockedId == null
     */
    public Task removeBlocks(Long blockedId) {
        if (blockedId == null) {
            throw new IllegalArgumentException("blockedId не может быть null");
        }
        return withBlocksIds(removeFromList(blocksIds, blockedId, "blockedId"));
    }

    private static List<Long> addToList(List<Long> src, Long value, String fieldName) {
        if (value == null) {
            throw new IllegalArgumentException(fieldName + " не может быть null");
        }
        if (src.contains(value)) {
            return src;
        }
        List<Long> copy = new ArrayList<>(src);
        copy.add(value);
        return copy;
    }

    private static List<Long> removeFromList(List<Long> src, Long value, String fieldName) {
        if (value == null) {
            throw new IllegalArgumentException(fieldName + " не может быть null");
        }
        if (!src.contains(value)) {
            return src;
        }
        List<Long> copy = new ArrayList<>(src);
        copy.remove(value);
        return copy;
    }

    /**
     * Проверяет просрочку.
     *
     * @param now текущее время (передаётся снаружи для тестируемости)
     */
    public boolean isOverdue(LocalDateTime now) {
        return !archived && deadline != null
                && !isDone()
                && deadline.isBefore(now);
    }

    public boolean isBlocked() {
        return !blockedByIds.isEmpty();
    }

    public boolean hasSubtasks() {
        return !subtaskIds.isEmpty();
    }

    public boolean isDone() {
        return status == TaskStatus.DONE;
    }
}