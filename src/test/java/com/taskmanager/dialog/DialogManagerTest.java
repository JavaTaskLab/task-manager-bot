package com.taskmanager.dialog;

import com.taskmanager.model.Role;
import com.taskmanager.service.TaskService;
import com.taskmanager.service.UserService;
import com.taskmanager.storage.InMemoryTaskStorage;
import com.taskmanager.storage.InMemoryUserStorage;
import com.taskmanager.util.Messages;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("DialogManager — команды")
class DialogManagerTest {

    private DialogManager dialogManager;
    private UserService userService;
    private TaskService taskService;
    private Long userId;

    @BeforeEach
    void setUp() {
        Messages.setLocale("ru");
        var taskStorage = new InMemoryTaskStorage();
        var userStorage = new InMemoryUserStorage();
        userService = new UserService(userStorage);
        taskService = new TaskService(taskStorage, userStorage);
        dialogManager = new DialogManager(taskService, userService);

        userId = userService.createUser("Aleksa", Role.MANAGER).id();
        userService.createUser("Petrov", Role.EXECUTOR);
    }

    @Nested
    @DisplayName("create и describe")
    class CreateTests {

        @Test
        @DisplayName("создаёт задачу без описания и с описанием")
        void shouldCreate() {
            String r1 = dialogManager.processCommand(userId, "create \"Отчёт\"");
            assertTrue(r1.contains("Отчёт"));

            String r2 = dialogManager.processCommand(userId, "create \"Релиз\" \"Подготовить сборку\"");
            assertTrue(r2.contains("Релиз"));
            assertTrue(r2.contains("Подготовить сборку"));
        }

        @Test
        @DisplayName("ошибки при пустой команде и отсутствии названия")
        void emptyAndMissingTitle() {
            assertFalse(dialogManager.processCommand(userId, "").isBlank());
            assertFalse(dialogManager.processCommand(userId, "create").isBlank());
        }

        @Test
        @DisplayName("describe добавляет описание и проверяет аргументы")
        void shouldDescribe() {
            dialogManager.processCommand(userId, "create \"Задача\"");
            assertFalse(dialogManager.processCommand(userId, "describe 1").isBlank());
            assertFalse(dialogManager.processCommand(userId, "describe 1 \"\"").isBlank());
            String ok = dialogManager.processCommand(userId, "describe 1 \"Новое описание\"");
            assertTrue(ok.contains("1"));
        }
    }

    @Nested
    @DisplayName("assign, status, deadline, my tasks, overdue")
    class WorkflowTests {

        @Test
        @DisplayName("полный цикл работы с задачей")
        void fullWorkflow() {
            dialogManager.processCommand(userId, "create \"Фича\"");

            // assign
            assertFalse(dialogManager.processCommand(userId, "assign 1").isBlank());
            assertTrue(dialogManager.processCommand(userId, "assign 1 @Unknown").contains("Unknown"));
            String assigned = dialogManager.processCommand(userId, "assign 1 @Petrov");
            assertTrue(assigned.contains("Petrov"));

            // status
            assertFalse(dialogManager.processCommand(userId, "status 1").isBlank());
            String statusResp = dialogManager.processCommand(userId, "status 1 to_do");
            assertTrue(statusResp.contains("Фича"));

            // deadline и overdue
            assertFalse(dialogManager.processCommand(userId, "deadline 1").isBlank());
            String deadlineResp = dialogManager.processCommand(userId, "deadline 1 2020-01-01");
            assertTrue(deadlineResp.contains("2020-01-01"));

            String overdueResp = dialogManager.processCommand(userId, "overdue");
            assertTrue(overdueResp.contains("Фича"));

            // my tasks для Petrov
            Long petrovId = userService.findByUsername("Petrov").id();
            String myTasks = dialogManager.processCommand(petrovId, "my tasks");
            assertTrue(myTasks.contains("Фича"));
            assertTrue(myTasks.contains("2020-01-01"));
        }

        @Test
        @DisplayName("пустые my tasks и overdue")
        void emptyMyTasksAndOverdue() {
            assertFalse(dialogManager.processCommand(userId, "my tasks").isBlank());
            assertFalse(dialogManager.processCommand(userId, "overdue").isBlank());
        }
    }

    @Nested
    @DisplayName("list, show, subtask, depend, help")
    class ViewAndLinksTests {

        @Test
        @DisplayName("показывает справку")
        void shouldShowHelp() {
            String response = dialogManager.processCommand(userId, "/help");
            assertTrue(response.contains("create"));
            assertTrue(response.contains("assign"));
            assertTrue(response.contains("list"));
        }

        @Test
        @DisplayName("пустой и древовидный list + show со всеми полями")
        void treeAndShowOutput() {
            assertTrue(dialogManager.processCommand(userId, "list").contains("Задач нет"));

            dialogManager.processCommand(userId, "create \"Родитель\" \"Описание\"");
            dialogManager.processCommand(userId, "create \"Ребёнок 1\"");
            dialogManager.processCommand(userId, "create \"Ребёнок 2\"");
            dialogManager.processCommand(userId, "create \"Блокер\"");

            assertFalse(dialogManager.processCommand(userId, "subtask 1").isBlank());
            dialogManager.processCommand(userId, "subtask 1 2");
            dialogManager.processCommand(userId, "subtask 1 3");

            assertFalse(dialogManager.processCommand(userId, "depend 1").isBlank());
            dialogManager.processCommand(userId, "depend 1 4");

            dialogManager.processCommand(userId, "assign 1 @Petrov");
            dialogManager.processCommand(userId, "deadline 1 2027-05-01");

            String list = dialogManager.processCommand(userId, "list");
            assertTrue(list.contains("#1"));
            assertTrue(list.contains("├──"));
            assertTrue(list.contains("└──"));
            assertTrue(list.contains("Petrov"));

            assertFalse(dialogManager.processCommand(userId, "show").isBlank());
            String show = dialogManager.processCommand(userId, "show 1");
            assertTrue(show.contains("Описание"));
            assertTrue(show.contains("Petrov"));
            assertTrue(show.contains("#2"));
            assertTrue(show.contains("#4"));
        }
    }

    @Nested
    @DisplayName("Обработка ошибок и авторегистрация")
    class ErrorTests {

        @Test
        @DisplayName("неизвестная команда и неизвестная задача")
        void unknownCommandAndTask() {
            assertTrue(dialogManager.processCommand(userId, "foobar").contains("Неизвестная команда"));
            assertTrue(dialogManager.processCommand(userId, "show 999").contains("Ошибка"));
        }

        @Test
        @DisplayName("автоматически регистрирует нового пользователя при первом обращении")
        void autoRegistersNewUser() {
            String resp = dialogManager.processCommand(77777L, "list");
            assertNotNull(userService.findById(77777L));
            assertTrue(resp.contains("Задач нет"));
        }
    }
}
