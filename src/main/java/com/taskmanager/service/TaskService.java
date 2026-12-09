package com.taskmanager.service;

import com.taskmanager.exception.PermissionDeniedException;
import com.taskmanager.exception.TaskNotFoundException;
import com.taskmanager.model.*;
import com.taskmanager.storage.TaskStorage;
import com.taskmanager.storage.UserStorage;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Бизнес-логика задач. Экземпляр, возвращаемый inWorkspace(), ограничен одним пространством. */
public class TaskService {
    private final TaskStorage taskStorage;
    private final UserStorage userStorage;
    private final Long workspaceId;
    private final Role workspaceRole;
    private final Set<Long> workspaceMemberIds;

    public TaskService(TaskStorage taskStorage, UserStorage userStorage) {
        this(taskStorage, userStorage, null, null, Set.of());
    }

    private TaskService(TaskStorage taskStorage, UserStorage userStorage,
                        Long workspaceId, Role workspaceRole, Set<Long> workspaceMemberIds) {
        this.taskStorage = taskStorage;
        this.userStorage = userStorage;
        this.workspaceId = workspaceId;
        this.workspaceRole = workspaceRole;
        this.workspaceMemberIds = workspaceMemberIds == null ? Set.of() : Set.copyOf(workspaceMemberIds);
    }

    /** Создаёт изолированный экземпляр для обработки одного сообщения одного участника. */
    public TaskService inWorkspace(Long workspaceId, Role role, Set<Long> memberIds) {
        if (workspaceId == null || workspaceId <= 0) throw new IllegalArgumentException("Некорректный workspaceId");
        if (role == null) throw new IllegalArgumentException("Роль участника не задана");
        return new TaskService(taskStorage, userStorage, workspaceId, role, memberIds);
    }

    public Task createTask(String title, Long creatorId) {
        User actor = requireActor(creatorId);
        if (!actor.role().canCreateTasks()) throw new PermissionDeniedException("Нет прав на создание задач");
        Task task = Task.create(title, creatorId);
        return taskStorage.save(bindWorkspace(task));
    }

    public Task createTask(String title, String description, Long creatorId) {
        User actor = requireActor(creatorId);
        if (!actor.role().canCreateTasks()) throw new PermissionDeniedException("Нет прав на создание задач");
        Task task = Task.create(title, description, creatorId);
        return taskStorage.save(bindWorkspace(task));
    }

    public Task setDescription(Long taskId, String description, Long actorId) {
        Task task = requireTask(taskId);
        User actor = requireActor(actorId);
        if (!actor.role().canCreateTasks()) throw new PermissionDeniedException("Нет прав на изменение описания");
        return taskStorage.save(task.withDescription(description));
    }

    public Task assignTask(Long taskId, Long assigneeId, Long actorId) {
        Task task = requireTask(taskId);
        User actor = requireActor(actorId);
        if (!actor.role().canAssignTasks()) throw new PermissionDeniedException("Только менеджер может назначать задачи");
        if (assigneeId != null) {
            requireUser(assigneeId);
            requireWorkspaceMember(assigneeId);
        }
        return taskStorage.save(task.withAssigneeId(assigneeId));
    }

    public Task changeStatus(Long taskId, TaskStatus newStatus, Long actorId) {
        Task task = requireTask(taskId);
        User actor = requireActor(actorId);
        if (!actor.role().canChangeStatus()) throw new PermissionDeniedException("Нет прав на изменение статуса");
        if (!task.status().canTransitionTo(newStatus)) {
            throw new IllegalArgumentException("Нельзя перейти из " + task.status().getDisplayName()
                    + " в " + newStatus.getDisplayName());
        }
        if (newStatus == TaskStatus.IN_PROGRESS) {
            checkParentStarted(task);
            checkNotBlocked(task);
        }
        if (newStatus == TaskStatus.DONE) checkSubtasksDone(task);
        Task updated = taskStorage.save(task.withStatus(newStatus));
        if (newStatus == TaskStatus.DONE) unblockDependentTasks(taskId);
        return updated;
    }

    public Task setDeadline(Long taskId, LocalDateTime deadline, Long actorId) {
        Task task = requireTask(taskId);
        User actor = requireActor(actorId);
        if (!actor.role().canSetDeadline()) throw new PermissionDeniedException("Только менеджер может ставить дедлайн");
        return taskStorage.save(task.withDeadline(deadline));
    }

    public void addSubtask(Long parentId, Long childId, Long actorId) {
        Task parent = requireTask(parentId);
        Task child = requireTask(childId);
        User actor = requireActor(actorId);
        if (!actor.role().canCreateTasks()) throw new PermissionDeniedException("Нет прав на создание подзадач");
        if (parentId.equals(childId)) throw new IllegalArgumentException("Задача не может быть подзадачей самой себя");
        Long existingParent = findParentId(childId);
        if (existingParent != null && !existingParent.equals(parentId)) {
            throw new IllegalArgumentException("Задача #" + childId + " уже является подзадачей #" + existingParent);
        }
        if (isDescendant(childId, parentId)) {
            throw new IllegalArgumentException("Нельзя добавить: задача #" + parentId + " уже является потомком #" + childId);
        }
        taskStorage.save(parent.addSubtask(child.id()));
    }

    public void addDependency(Long taskId, Long dependsOnId, Long actorId) {
        Task task = requireTask(taskId);
        Task dependsOn = requireTask(dependsOnId);
        User actor = requireActor(actorId);
        if (!actor.role().canAssignTasks()) throw new PermissionDeniedException("Только менеджер может добавлять зависимости");
        if (taskId.equals(dependsOnId)) throw new IllegalArgumentException("Задача не может зависеть от самой себя");
        if (wouldCreateCycle(taskId, dependsOnId)) throw new IllegalArgumentException("Зависимость создаст цикл");
        taskStorage.save(task.addBlockedBy(dependsOnId));
        taskStorage.save(dependsOn.addBlocks(taskId));
    }

    public Task getTask(Long taskId) { return requireTask(taskId); }

    /** Soft-delete: managers may archive any task; executors may archive tasks they created or are assigned to. */
    public Task archiveTask(Long taskId, Long actorId) {
        Task task = requireTask(taskId);
        User actor = requireActor(actorId);
        boolean manager = actor.role() == Role.MANAGER;
        boolean ownsTask = actorId.equals(task.creatorId()) || actorId.equals(task.assigneeId());
        if (!manager && !(actor.role() == Role.EXECUTOR && ownsTask)) {
            throw new PermissionDeniedException("Удалять задачу могут менеджер или исполнитель своей задачи");
        }
        return taskStorage.save(task.archive(LocalDateTime.now()));
    }

    /** Only managers may restore archived tasks. */
    public Task restoreTask(Long taskId, Long actorId) {
        Task task = requireTaskIncludingArchived(taskId);
        User actor = requireActor(actorId);
        if (actor.role() != Role.MANAGER) {
            throw new PermissionDeniedException("Восстанавливать задачи может только менеджер");
        }
        if (!task.archived()) throw new IllegalArgumentException("Задача не находится в архиве");
        return taskStorage.save(task.restore());
    }

    /** Archived task list is visible to managers only. */
    public List<Task> getArchivedTasks(Long actorId) {
        User actor = requireActor(actorId);
        if (actor.role() != Role.MANAGER) {
            throw new PermissionDeniedException("Просматривать архив задач может только менеджер");
        }
        return tasksInScopeIncludingArchived().stream().filter(Task::archived).toList();
    }

    /** Returns an archived task after verifying manager access and workspace ownership. */
    public Task getArchivedTaskForPurge(Long taskId, Long actorId) {
        User actor = requireActor(actorId);
        if (actor.role() != Role.MANAGER) {
            throw new PermissionDeniedException("Окончательно удалять задачи может только менеджер");
        }
        Task task = requireTaskIncludingArchived(taskId);
        if (!task.archived()) {
            throw new IllegalArgumentException("Сначала переместите задачу в архив командой /delete " + taskId);
        }
        return task;
    }

    /** Permanently deletes only an archived task in the current workspace; managers only. */
    public Task purgeArchivedTask(Long taskId, Long actorId) {
        Task task = getArchivedTaskForPurge(taskId, actorId);
        if (!taskStorage.deletePermanently(taskId, workspaceId)) {
            throw new TaskNotFoundException("Задача больше не находится в архиве: " + taskId);
        }
        return task;
    }

    public List<Task> getMyTasks(Long userId) {
        requireActor(userId);
        return tasksInScope().stream().filter(t -> userId.equals(t.assigneeId())).toList();
    }

    public List<Task> getOverdueTasks(LocalDateTime now) {
        return tasksInScope().stream().filter(t -> t.isOverdue(now)).toList();
    }

    public List<Task> getAllTasks() { return tasksInScope(); }

    public List<Task> getTasksByStatus(TaskStatus status) {
        return tasksInScope().stream().filter(t -> t.status() == status).toList();
    }

    private Task bindWorkspace(Task task) {
        return workspaceId == null ? task : task.withWorkspaceId(workspaceId);
    }

    private List<Task> tasksInScope() {
        return tasksInScopeIncludingArchived().stream().filter(task -> !task.archived()).toList();
    }

    private List<Task> tasksInScopeIncludingArchived() {
        return workspaceId == null ? taskStorage.findAll() : taskStorage.findByWorkspaceId(workspaceId);
    }

    private User requireActor(Long actorId) {
        User user = requireUser(actorId);
        if (workspaceId == null) return user;
        if (!workspaceMemberIds.contains(actorId)) throw new PermissionDeniedException("Вы не состоите в этом рабочем пространстве");
        return user.withRole(workspaceRole);
    }

    private void requireWorkspaceMember(Long userId) {
        if (workspaceId != null && !workspaceMemberIds.contains(userId)) {
            throw new IllegalArgumentException("Исполнитель не состоит в этом рабочем пространстве. Сначала добавьте его командой /invite.");
        }
    }

    private void checkParentStarted(Task task) {
        Long parentId = findParentId(task.id());
        if (parentId == null) return;
        Task parent = requireTask(parentId);
        TaskStatus ps = parent.status();
        if (ps == TaskStatus.BACKLOG || ps == TaskStatus.TO_DO) {
            throw new IllegalStateException("Нельзя начать подзадачу #" + task.id()
                    + ": родительская задача #" + parentId + " ещё не начата (статус: " + ps.getDisplayName() + ")");
        }
    }

    private void checkSubtasksDone(Task task) {
        for (Long subtaskId : task.subtaskIds()) {
            Task subtask = taskStorage.findById(subtaskId).orElse(null);
            if (subtask == null || subtask.archived()) continue;
            if (workspaceId != null && !workspaceId.equals(subtask.workspaceId())) continue;
            if (!subtask.isDone()) throw new IllegalStateException("Нельзя завершить задачу #" + task.id()
                    + ": подзадача #" + subtaskId + " ещё не завершена (статус: " + subtask.status().getDisplayName() + ")");
        }
    }

    private Long findParentId(Long taskId) {
        return tasksInScope().stream().filter(t -> t.subtaskIds().contains(taskId))
                .map(Task::id).findFirst().orElse(null);
    }

    private boolean isDescendant(Long ancestorId, Long candidateId) {
        Task ancestor = taskStorage.findById(ancestorId).orElse(null);
        if (ancestor == null || ancestor.archived()) return false;
        if (workspaceId != null && !workspaceId.equals(ancestor.workspaceId())) return false;
        for (Long childId : ancestor.subtaskIds()) {
            if (childId.equals(candidateId)) return true;
            if (isDescendant(childId, candidateId)) return true;
        }
        return false;
    }

    private void checkNotBlocked(Task task) {
        for (Long blockingId : task.blockedByIds()) {
            Task blocking = taskStorage.findById(blockingId).orElse(null);
            if (blocking == null || blocking.archived()) continue;
            if (workspaceId != null && !workspaceId.equals(blocking.workspaceId())) continue;
            if (!blocking.isDone()) throw new IllegalStateException("Задача заблокирована задачей #" + blockingId);
        }
    }

    private void unblockDependentTasks(Long doneTaskId) {
        Task doneTask = requireTask(doneTaskId);
        for (Long blockedId : doneTask.blocksIds()) {
            taskStorage.findById(blockedId).filter(blocked -> !blocked.archived())
                    .filter(blocked -> workspaceId == null || workspaceId.equals(blocked.workspaceId())).ifPresent(blocked -> {
                if (blocked.status() == TaskStatus.BLOCKED) {
                    Long parentId = findParentId(blockedId);
                    if (parentId != null) {
                        Task parent = requireTask(parentId);
                        if (parent.status() == TaskStatus.BACKLOG || parent.status() == TaskStatus.TO_DO) return;
                    }
                    taskStorage.save(blocked.withStatus(TaskStatus.TO_DO));
                }
            });
        }
    }

    private boolean wouldCreateCycle(Long taskId, Long dependsOnId) {
        return hasPath(dependsOnId, taskId, new HashSet<>());
    }

    private boolean hasPath(Long from, Long to, Set<Long> visited) {
        if (from.equals(to)) return true;
        if (!visited.add(from)) return false;
        Task node = taskStorage.findById(from).orElse(null);
        if (node == null || node.archived()) return false;
        if (workspaceId != null && !workspaceId.equals(node.workspaceId())) return false;
        return node.blockedByIds().stream().anyMatch(id -> hasPath(id, to, visited));
    }

    private Task requireTask(Long taskId) {
        Task task = requireTaskIncludingArchived(taskId);
        if (task.archived()) throw new TaskNotFoundException("Задача не найдена: " + taskId);
        return task;
    }

    private Task requireTaskIncludingArchived(Long taskId) {
        Task task = taskStorage.findById(taskId)
                .orElseThrow(() -> new TaskNotFoundException("Задача не найдена: " + taskId));
        if (workspaceId != null && !workspaceId.equals(task.workspaceId())) {
            // Не раскрываем существование чужой задачи.
            throw new TaskNotFoundException("Задача не найдена: " + taskId);
        }
        return task;
    }

    private User requireUser(Long userId) {
        return userStorage.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден: " + userId));
    }
}
