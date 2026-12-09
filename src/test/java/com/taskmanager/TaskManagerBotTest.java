package com.taskmanager;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.taskmanager.model.Role;
import com.taskmanager.model.Workspace;
import com.taskmanager.workspace.WorkspaceService;
import com.taskmanager.model.Task;
import com.taskmanager.service.TaskService;
import com.taskmanager.service.UserService;
import com.taskmanager.storage.InMemoryTaskStorage;
import com.taskmanager.storage.InMemoryUserStorage;
import com.taskmanager.util.Messages;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("TaskManagerBot — обработка событий VK и мультиаккаунтность")
class TaskManagerBotTest {

    private TestableBot bot;
    private TaskService taskService;
    private UserService userService;
    private List<String> sentMessages;

    // Наследник для перехвата исходящих сообщений без реальных HTTP-запросов в ВК
    static class TestableBot extends TaskManagerBot {
        private final List<String> outbox;

        TestableBot(TaskService ts, UserService us, List<String> outbox) {
            this(ts, us, outbox, Set.of());
        }

        TestableBot(TaskService ts, UserService us, List<String> outbox, Set<Long> admins) {
            super(12345L, "dummy_token", ts, us, admins);
            this.outbox = outbox;
        }

        TestableBot(TaskService ts, UserService us, WorkspaceService workspaceService, List<String> outbox) {
            super(12345L, "dummy_token", ts, us, workspaceService, Set.of());
            this.outbox = outbox;
        }

        @Override
        public void sendMessage(int peerId, String text, String keyboardJson) {
            outbox.add(peerId + ":" + text);
        }
    }

    @BeforeEach
    void setUp() {
        Messages.setLocale("ru");
        var taskStorage = new InMemoryTaskStorage();
        var userStorage = new InMemoryUserStorage();
        userService = new UserService(userStorage);
        taskService = new TaskService(taskStorage, userStorage);
        sentMessages = new ArrayList<>();
        bot = new TestableBot(taskService, userService, sentMessages);
    }

    @Test
    @DisplayName("регистрирует пользователя при message_allow и шлёт приветствие")
    void handlesMessageAllow() {
        JsonObject update = JsonParser.parseString("""
            {
              "type": "message_allow",
              "object": { "user_id": 555111 }
            }
            """).getAsJsonObject();

        bot.handleRawUpdate(update);

        assertNotNull(userService.findById(555111L));
        assertEquals(1, sentMessages.size());
    }

    @Test
    @DisplayName("обрабатывает команды и кнопки меню")
    void handlesMenuButtonsAndCommands() {
        bot.handleRawUpdate(buildMessageEvent(292228547, 292228547, "Start"));
        bot.handleRawUpdate(buildMessageEvent(292228547, 292228547, "create \"Тестовая задача\""));
        bot.handleRawUpdate(buildMessageEvent(292228547, 292228547, "📊 All tasks"));
        bot.handleRawUpdate(buildMessageEvent(292228547, 292228547, "📋 My tasks"));
        bot.handleRawUpdate(buildMessageEvent(292228547, 292228547, "⏰ Overdue"));
        bot.handleRawUpdate(buildMessageEvent(292228547, 292228547, "❓ Help"));

        assertEquals(6, sentMessages.size());
        assertTrue(sentMessages.get(2).contains("Тестовая задача"));
    }

    @Test
    @DisplayName("игнорирует неизвестные типы событий и пустые сообщения")
    void ignoresIrrelevantEvents() {
        JsonObject typing = JsonParser.parseString("{\"type\":\"message_typing_state\"}").getAsJsonObject();
        bot.handleRawUpdate(typing);
        assertTrue(sentMessages.isEmpty());
    }

    @Test
    @DisplayName("разные VK-аккаунты получают отдельные профили и свои задачи")
    void supportsMultipleAccounts() {
        bot.handleRawUpdate(buildMessageEvent(1001, 1001, "create \"Задача первого\""));
        bot.handleRawUpdate(buildMessageEvent(1002, 1002, "create \"Задача второго\""));

        // У каждого аккаунта свой пользователь с VK ID в качестве id
        assertEquals(1001L, userService.findById(1001L).id());
        assertEquals(1002L, userService.findById(1002L).id());

        // Первый зарегистрировавшийся — менеджер, второй — исполнитель
        assertEquals(Role.MANAGER, userService.findById(1001L).role());
        assertEquals(Role.EXECUTOR, userService.findById(1002L).role());

        // Задачи принадлежат разным авторам
        List<Task> tasks = taskService.getAllTasks();
        assertEquals(2, tasks.size());
        assertEquals(Set.of(1001L, 1002L),
                Set.copyOf(tasks.stream().map(Task::creatorId).toList()));

        assertEquals(2, sentMessages.size());
        assertTrue(sentMessages.get(0).startsWith("1001:"));
        assertTrue(sentMessages.get(1).startsWith("1002:"));
    }

    @Test
    @DisplayName("в беседе автор определяется по from_id, ответ уходит в чат (peer_id)")
    void handlesGroupChatByAuthor() {
        long chatPeerId = 2_000_000_001L;
        long authorVkId = 777L;

        bot.handleRawUpdate(buildMessageEvent(chatPeerId, authorVkId, "create \"Задача из беседы\""));

        assertEquals(1, sentMessages.size());
        assertTrue(sentMessages.get(0).startsWith(chatPeerId + ":"),
                "ответ должен уйти в беседу, а не в личку");
        assertTrue(sentMessages.get(0).contains("Задача из беседы"));

        // Пользователь зарегистрирован именно по автору сообщения
        assertNotNull(userService.findById(authorVkId));
        assertEquals(authorVkId, taskService.getAllTasks().get(0).creatorId());
    }

    @Test
    @DisplayName("в общей беседе первый участник становится менеджером, следующие — исполнителями")
    void createsGroupWorkspaceAndRegistersParticipants() {
        long chatPeerId = 2_000_000_123L;
        WorkspaceService spaces = new WorkspaceService();
        TestableBot groupBot = new TestableBot(taskService, userService, spaces, sentMessages);

        groupBot.handleRawUpdate(buildMessageEvent(chatPeerId, 501L, "/workspace"));
        Workspace workspace = spaces.findByPeerId(chatPeerId);

        assertNotNull(workspace);
        assertEquals(Workspace.Type.GROUP, workspace.type());
        assertEquals(501L, workspace.ownerId());
        assertEquals(Role.MANAGER, spaces.member(workspace.id(), 501L).role());
        assertTrue(sentMessages.get(0).contains("Рабочее пространство"));

        groupBot.handleRawUpdate(buildMessageEvent(chatPeerId, 502L, "/myrole"));

        assertEquals(Role.EXECUTOR, spaces.member(workspace.id(), 502L).role());
        assertEquals(2, spaces.members(workspace.id()).size());
        assertTrue(sentMessages.get(1).contains("Исполнитель"));

        // A manager can register a VK participant even before that person writes to the bot.
        groupBot.handleRawUpdate(buildMessageEvent(chatPeerId, 501L, "/invite 503"));
        assertNotNull(userService.findById(503L));
        assertEquals(Role.EXECUTOR, spaces.member(workspace.id(), 503L).role());

        groupBot.handleRawUpdate(buildMessageEvent(chatPeerId, 501L, "/role 503 observer"));
        assertEquals(Role.OBSERVER, spaces.member(workspace.id(), 503L).role());

        groupBot.handleRawUpdate(buildMessageEvent(chatPeerId, 503L, "/myrole"));
        assertTrue(sentMessages.get(sentMessages.size() - 1).contains("Наблюдатель"));
        assertEquals(3, spaces.members(workspace.id()).size());
    }

    @Test
    @DisplayName("игнорирует сообщения от сообществ и ботов (from_id < 0)")
    void ignoresCommunityMessages() {
        bot.handleRawUpdate(buildMessageEvent(2_000_000_001L, -100_500L, "create \"Спам\""));

        assertTrue(sentMessages.isEmpty());
        assertTrue(taskService.getAllTasks().isEmpty());
    }

    @Test
    @DisplayName("аккаунты из BOT_ADMINS получают роль менеджера")
    void adminsFromConfigGetManagerRole() {
        TestableBot adminBot = new TestableBot(taskService, userService, sentMessages, Set.of(900L));

        adminBot.handleRawUpdate(buildMessageEvent(900, 900, "whoami"));
        adminBot.handleRawUpdate(buildMessageEvent(901, 901, "whoami"));

        assertEquals(Role.MANAGER, userService.findById(900L).role());
        assertEquals(Role.EXECUTOR, userService.findById(901L).role());

        assertTrue(sentMessages.get(0).contains("900"));
        assertTrue(sentMessages.get(1).contains("Менеджер"), "в личном пространстве владелец является менеджером");
    }

    @Test
    @DisplayName("whoami показывает VK ID, имя и роль пользователя")
    void whoAmIShowsProfile() {
        bot.handleRawUpdate(buildMessageEvent(4242, 4242, "whoami"));

        assertEquals(1, sentMessages.size());
        String message = sentMessages.get(0);
        assertTrue(message.startsWith("4242:"));
        assertTrue(message.contains("4242"));
        assertTrue(message.contains("user_4242"));
        assertTrue(message.contains("Менеджер"));
    }

    private JsonObject buildMessageEvent(long peerId, long fromId, String text) {
        JsonObject msg = new JsonObject();
        msg.addProperty("peer_id", peerId);
        msg.addProperty("from_id", fromId);
        msg.addProperty("text", text);

        JsonObject obj = new JsonObject();
        obj.add("message", msg);

        JsonObject root = new JsonObject();
        root.addProperty("type", "message_new");
        root.add("object", obj);
        return root;
    }
}
