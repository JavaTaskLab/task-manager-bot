package com.taskmanager.service;

import com.taskmanager.exception.PermissionDeniedException;
import com.taskmanager.model.Role;
import com.taskmanager.model.Task;
import com.taskmanager.storage.InMemoryTaskStorage;
import com.taskmanager.storage.InMemoryUserStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TaskArchiveTest {
    private InMemoryTaskStorage tasks;
    private UserService users;
    private TaskService manager;
    private TaskService executor;
    private TaskService observer;
    private Long managerId;
    private Long executorId;
    private Long observerId;

    @BeforeEach
    void setUp() {
        tasks = new InMemoryTaskStorage();
        InMemoryUserStorage userStorage = new InMemoryUserStorage();
        users = new UserService(userStorage);
        managerId = users.createUser("manager", Role.MANAGER).id();
        executorId = users.createUser("executor", Role.EXECUTOR).id();
        observerId = users.createUser("observer", Role.OBSERVER).id();
        Set<Long> members = Set.of(managerId, executorId, observerId);
        TaskService root = new TaskService(tasks, userStorage);
        manager = root.inWorkspace(700L, Role.MANAGER, members);
        executor = root.inWorkspace(700L, Role.EXECUTOR, members);
        observer = root.inWorkspace(700L, Role.OBSERVER, members);
    }

    @Test
    void managerCanArchiveAndRestoreAndArchivedTaskIsHiddenFromActiveLists() {
        Task created = manager.createTask("Prepare report", managerId);

        Task archived = manager.archiveTask(created.id(), managerId);
        assertTrue(archived.archived());
        assertNotNull(archived.archivedAt());
        assertTrue(manager.getAllTasks().isEmpty());
        assertEquals(1, manager.getArchivedTasks(managerId).size());
        assertThrows(RuntimeException.class, () -> manager.getTask(created.id()));

        Task restored = manager.restoreTask(created.id(), managerId);
        assertFalse(restored.archived());
        assertNull(restored.archivedAt());
        assertEquals(1, manager.getAllTasks().size());
        assertTrue(manager.getArchivedTasks(managerId).isEmpty());
    }

    @Test
    void executorCanArchiveOnlyTaskTheyCreatedOrAreAssignedTo() {
        Task own = executor.createTask("My task", executorId);
        assertTrue(executor.archiveTask(own.id(), executorId).archived());

        Task someoneElses = manager.createTask("Manager task", managerId);
        assertThrows(PermissionDeniedException.class,
                () -> executor.archiveTask(someoneElses.id(), executorId));
    }

    @Test
    void observerCannotArchiveAndOnlyManagerCanRestore() {
        Task task = manager.createTask("Task", managerId);
        assertThrows(PermissionDeniedException.class,
                () -> observer.archiveTask(task.id(), observerId));

        Task archived = manager.archiveTask(task.id(), managerId);
        assertThrows(PermissionDeniedException.class,
                () -> executor.restoreTask(archived.id(), executorId));
    }
}
