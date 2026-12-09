package com.taskmanager.workspace;

import com.taskmanager.exception.TaskNotFoundException;
import com.taskmanager.model.Role;
import com.taskmanager.model.Task;
import com.taskmanager.model.Workspace;
import com.taskmanager.model.WorkspaceMember;
import com.taskmanager.service.TaskService;
import com.taskmanager.service.UserService;
import com.taskmanager.storage.InMemoryTaskStorage;
import com.taskmanager.storage.InMemoryUserStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceIsolationTest {
    private InMemoryTaskStorage taskStorage;
    private InMemoryUserStorage userStorage;
    private UserService userService;
    private TaskService taskService;
    private WorkspaceService workspaceService;

    @BeforeEach
    void setUp() {
        taskStorage = new InMemoryTaskStorage();
        userStorage = new InMemoryUserStorage();
        userService = new UserService(userStorage);
        taskService = new TaskService(taskStorage, userStorage);
        workspaceService = new WorkspaceService();
        userService.getOrCreate(10L, "user_10", Role.EXECUTOR);
        userService.getOrCreate(20L, "user_20", Role.EXECUTOR);
        userService.getOrCreate(30L, "user_30", Role.EXECUTOR);
    }

    @Test
    void personalSpacesAreIndependent() {
        Workspace first = workspaceService.getOrCreate(10L, 10L, false);
        Workspace second = workspaceService.getOrCreate(20L, 20L, false);
        WorkspaceMember firstMember = workspaceService.ensureMember(first, 10L);
        WorkspaceMember secondMember = workspaceService.ensureMember(second, 20L);

        TaskService firstTasks = taskService.inWorkspace(first.id(), firstMember.role(), Set.of(10L));
        TaskService secondTasks = taskService.inWorkspace(second.id(), secondMember.role(), Set.of(20L));
        Task privateOne = firstTasks.createTask("Личная задача 10", 10L);
        Task privateTwo = secondTasks.createTask("Личная задача 20", 20L);

        assertNotEquals(privateOne.workspaceId(), privateTwo.workspaceId());
        assertEquals(1, firstTasks.getAllTasks().size());
        assertEquals(1, secondTasks.getAllTasks().size());
        assertThrows(TaskNotFoundException.class, () -> firstTasks.getTask(privateTwo.id()));
        assertThrows(TaskNotFoundException.class, () -> secondTasks.getTask(privateOne.id()));
    }

    @Test
    void sameUserCanHaveDifferentRolesInDifferentGroupChats() {
        Workspace firstChat = workspaceService.getOrCreate(2_000_000_001L, 10L, true);
        Workspace secondChat = workspaceService.getOrCreate(2_000_000_002L, 20L, true);
        WorkspaceMember inFirst = workspaceService.ensureMember(firstChat, 10L);
        WorkspaceMember inSecond = workspaceService.ensureMember(secondChat, 10L);

        assertEquals(Role.MANAGER, inFirst.role());
        assertEquals(Role.EXECUTOR, inSecond.role());
        assertNotEquals(firstChat.id(), secondChat.id());
    }

    @Test
    void observerCannotModifyTasksButCanReadThem() {
        Workspace group = workspaceService.getOrCreate(2_000_000_003L, 10L, true);
        workspaceService.ensureMember(group, 30L);
        TaskService manager = taskService.inWorkspace(group.id(), Role.MANAGER, Set.of(10L, 30L));
        Task task = manager.createTask("Совместная задача", 10L);
        TaskService observer = taskService.inWorkspace(group.id(), Role.OBSERVER, Set.of(10L, 30L));

        assertEquals(task.id(), observer.getTask(task.id()).id());
        assertThrows(RuntimeException.class, () -> observer.createTask("Нельзя", 30L));
    }
}
