package com.taskmanager.service;

import com.taskmanager.exception.PermissionDeniedException;
import com.taskmanager.model.Role;
import com.taskmanager.model.Task;
import com.taskmanager.storage.InMemoryTaskStorage;
import com.taskmanager.storage.InMemoryUserStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("TaskService — окончательное удаление архивных задач")
class TaskPurgeTest {
    private InMemoryTaskStorage taskStorage;
    private InMemoryUserStorage userStorage;
    private UserService userService;
    private Long managerId;
    private Long executorId;
    private TaskService managerTasks;

    @BeforeEach
    void setUp() {
        taskStorage = new InMemoryTaskStorage();
        userStorage = new InMemoryUserStorage();
        userService = new UserService(userStorage);
        managerId = userService.createUser("manager", Role.MANAGER).id();
        executorId = userService.createUser("executor", Role.EXECUTOR).id();
        managerTasks = new TaskService(taskStorage, userStorage)
                .inWorkspace(9001L, Role.MANAGER, Set.of(managerId, executorId));
    }

    @Test
    @DisplayName("manager can permanently delete archived task and all same-workspace references are cleaned")
    void permanentlyDeletesArchivedTaskAndCleansRelations() {
        Task parent = managerTasks.createTask("Parent", managerId);
        Task child = managerTasks.createTask("Child", managerId);
        Task blocker = managerTasks.createTask("Blocker", managerId);
        Task dependent = managerTasks.createTask("Dependent", managerId);

        managerTasks.addSubtask(parent.id(), child.id(), managerId);
        managerTasks.addDependency(dependent.id(), blocker.id(), managerId);
        managerTasks.archiveTask(child.id(), managerId);
        managerTasks.archiveTask(blocker.id(), managerId);

        Task childPreview = managerTasks.getArchivedTaskForPurge(child.id(), managerId);
        assertEquals("Child", childPreview.title());
        assertEquals("Child", managerTasks.purgeArchivedTask(child.id(), managerId).title());
        assertTrue(taskStorage.findById(child.id()).isEmpty());
        assertFalse(taskStorage.findById(parent.id()).orElseThrow().subtaskIds().contains(child.id()));

        managerTasks.purgeArchivedTask(blocker.id(), managerId);
        assertTrue(taskStorage.findById(blocker.id()).isEmpty());
        assertFalse(taskStorage.findById(dependent.id()).orElseThrow().blockedByIds().contains(blocker.id()));
    }

    @Test
    @DisplayName("non-manager cannot permanently delete archived task")
    void executorCannotPurge() {
        Task task = managerTasks.createTask("Archived", managerId);
        managerTasks.archiveTask(task.id(), managerId);
        TaskService executorTasks = new TaskService(taskStorage, userStorage)
                .inWorkspace(9001L, Role.EXECUTOR, Set.of(managerId, executorId));

        assertThrows(PermissionDeniedException.class,
                () -> executorTasks.purgeArchivedTask(task.id(), executorId));
        assertTrue(taskStorage.findById(task.id()).isPresent());
    }

    @Test
    @DisplayName("cannot permanently delete a task before archiving it")
    void cannotPurgeActiveTask() {
        Task task = managerTasks.createTask("Active", managerId);
        assertThrows(IllegalArgumentException.class,
                () -> managerTasks.getArchivedTaskForPurge(task.id(), managerId));
        assertTrue(taskStorage.findById(task.id()).isPresent());
    }

    @Test
    @DisplayName("cannot permanently delete a task from another workspace")
    void cannotPurgeTaskFromAnotherWorkspace() {
        Task other = new TaskService(taskStorage, userStorage)
                .inWorkspace(9002L, Role.MANAGER, Set.of(managerId))
                .createTask("Other workspace", managerId);
        TaskService otherWorkspace = new TaskService(taskStorage, userStorage)
                .inWorkspace(9002L, Role.MANAGER, Set.of(managerId));
        otherWorkspace.archiveTask(other.id(), managerId);

        assertThrows(com.taskmanager.exception.TaskNotFoundException.class,
                () -> managerTasks.getArchivedTaskForPurge(other.id(), managerId));
        assertTrue(taskStorage.findById(other.id()).isPresent());
    }
}
