package com.taskmanager;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.taskmanager.dialog.DialogManager;
import com.taskmanager.dialog.command.CommandParser;
import com.taskmanager.dialog.command.CommandType;
import com.taskmanager.model.User;
import com.taskmanager.service.TaskService;
import com.taskmanager.service.UserService;
import com.taskmanager.util.Messages;
import com.taskmanager.vk.VkKeyboardBuilder;
import com.taskmanager.vk.dto.VkMessage;
import com.taskmanager.vk.dto.VkUpdate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ThreadLocalRandom;

public class TaskManagerBot {

    private static final Logger logger = LoggerFactory.getLogger(TaskManagerBot.class);

    private final Long groupId;
    private final String accessToken;
    private final HttpClient httpClient;
    private final DialogManager dialogManager;
    private final UserService userService;
    private final Gson gson = new Gson();
    private final String mainKeyboardJson;

    public TaskManagerBot(Long groupId, String accessToken,
                          TaskService taskService, UserService userService) {
        this.groupId = groupId;
        this.accessToken = accessToken.trim();
        this.httpClient = HttpClient.newHttpClient();
        this.userService = userService;
        this.dialogManager = new DialogManager(taskService, userService);
        this.mainKeyboardJson = buildMainKeyboard();
        logger.info("Бот создан. groupId={}", groupId);
    }

    public Long getGroupId() { return groupId; }
    public String getAccessToken() { return accessToken; }

    public void handleRawUpdate(JsonObject rawUpdate) {
        VkUpdate update = gson.fromJson(rawUpdate, VkUpdate.class);

        if (update.isMessageAllow()) {
            int userId = update.getAllowUserId();
            ensureUserRegistered((long) userId);
            sendStartMessage(userId);
            return;
        }

        if (!update.isMessageNew()) return;

        VkMessage message = update.getMessage();
        if (message == null || message.text == null) return;

        long peerId = message.peer_id;
        logger.info("Получено сообщение (peerId={}): {}", peerId, message.text);

        User user = ensureUserRegistered(peerId);
        String text = message.text.trim();

        CommandType commandType;
        String normalizedText;

        if (text.contains("All tasks") || text.contains("Все задачи")) {
            commandType = CommandType.LIST;
            normalizedText = "list";
        } else if (text.contains("My tasks") || text.contains("Мои задачи")) {
            commandType = CommandType.MY_TASKS;
            normalizedText = "my tasks";
        } else if (text.contains("Overdue") || text.contains("Просроченные")) {
            commandType = CommandType.OVERDUE;
            normalizedText = "overdue";
        } else if (text.contains("Help") || text.contains("Помощь")) {
            commandType = CommandType.HELP;
            normalizedText = "/help";
        } else {
            commandType = CommandParser.fromButtonText(text);
            normalizedText = text;
        }

        if (commandType == CommandType.START) {
            sendMainMenu(message.peer_id);
            return;
        }

        String response = dialogManager.processCommand(user.id(), commandType, normalizedText);
        sendMessage(message.peer_id, response, mainKeyboardJson);
    }

    private User ensureUserRegistered(long vkUserId) {
        User existing = userService.findById(vkUserId);
        if (existing != null) {
            return existing;
        }
        User created = userService.getOrCreate(vkUserId, "user_" + vkUserId, null);
        logger.info("Новый пользователь зарегистрирован: id={}, role={}", created.id(), created.role());
        return created;
    }

    private void sendStartMessage(int peerId) {
        String startKeyboard = VkKeyboardBuilder.create()
                .oneTime(true)
                .addRow()
                .addTextButton(Messages.get("vk.btn_start"), "positive")
                .build();
        sendMessage(peerId, Messages.get("vk.start_welcome"), startKeyboard);
    }

    private void sendMainMenu(int peerId) {
        sendMessage(peerId, Messages.get("vk.menu_main"), mainKeyboardJson);
    }

    private String buildMainKeyboard() {
        return VkKeyboardBuilder.create()
                .oneTime(false)
                .addRow()
                .addTextButton(Messages.get("vk.btn_my_tasks"), "primary")
                .addTextButton(Messages.get("vk.btn_all_tasks"), "secondary")
                .addRow()
                .addTextButton(Messages.get("vk.btn_overdue"), "negative")
                .addTextButton(Messages.get("vk.btn_help"), "secondary")
                .build();
    }

    public void sendMessage(int peerId, String text, String keyboardJson) {
        if (text == null || text.isBlank()) return;
        try {
            int randomId = ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
            String formBody = "peer_id=" + peerId
                    + "&message=" + URLEncoder.encode(text, StandardCharsets.UTF_8)
                    + "&keyboard=" + URLEncoder.encode(keyboardJson, StandardCharsets.UTF_8)
                    + "&random_id=" + randomId
                    + "&access_token=" + accessToken
                    + "&v=5.131";

            String host = "api." + "vk.com";
            String path = "/method/" + "messages.send";

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://" + host + path))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(formBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            String body = response.body() != null ? response.body().trim() : "";

            if (!body.startsWith("{")) {
                logger.error("VK API вернул не-JSON (HTTP {})", response.statusCode());
                return;
            }

            JsonObject json = JsonParser.parseString(body).getAsJsonObject();
            if (json.has("error")) {
                logger.error("VK API вернул ошибку: {}", json.getAsJsonObject("error"));
            }
        } catch (Exception e) {
            logger.error("Не удалось отправить сообщение в чат {}", peerId, e);
        }
    }
}
