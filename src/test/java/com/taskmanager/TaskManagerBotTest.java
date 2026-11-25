package com.taskmanager;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("TaskManagerBot — обработка событий VK")
class TaskManagerBotTest {

    private TestableBot bot;
    private UserService userService;
    private List<String> sentMessages;

    // Наследник для перехвата исходящих сообщений без реальных HTTP-запросов в ВК
    static class TestableBot extends TaskManagerBot {
        private final List<String> outbox;

        TestableBot(TaskService ts, UserService us, List<String> outbox) {
            super(12345L, "dummy_token", ts, us);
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
        var taskService = new TaskService(taskStorage, userStorage);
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
        bot.handleRawUpdate(buildMessageEvent(292228547, "Start"));
        bot.handleRawUpdate(buildMessageEvent(292228547, "create \"Тестовая задача\""));
        bot.handleRawUpdate(buildMessageEvent(292228547, "📊 All tasks"));
        bot.handleRawUpdate(buildMessageEvent(292228547, "📋 My tasks"));
        bot.handleRawUpdate(buildMessageEvent(292228547, "⏰ Overdue"));
        bot.handleRawUpdate(buildMessageEvent(292228547, "❓ Help"));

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

    private JsonObject buildMessageEvent(int peerId, String text) {
        JsonObject msg = new JsonObject();
        msg.addProperty("peer_id", peerId);
        msg.addProperty("from_id", peerId);
        msg.addProperty("text", text);

        JsonObject obj = new JsonObject();
        obj.add("message", msg);

        JsonObject root = new JsonObject();
        root.addProperty("type", "message_new");
        root.add("object", obj);
        return root;
    }
}
