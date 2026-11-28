package com.taskmanager;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.taskmanager.dialog.DialogManager;
import com.taskmanager.dialog.command.CommandParser;
import com.taskmanager.dialog.command.CommandType;
import com.taskmanager.model.Role;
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
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * VK-бот сообщества.
 *
 * <p>Поддерживает несколько аккаунтов одновременно:
 * <ul>
 *   <li>автор сообщения определяется по {@code from_id}, а не по {@code peer_id} —
 *       поэтому в беседе у каждого участника свой профиль и свои задачи;</li>
 *   <li>ответ отправляется в {@code peer_id}: в личку автору или в беседу;</li>
 *   <li>каждый VK-аккаунт регистрируется в БД один раз (id = VK ID);</li>
 *   <li>роли выдаются по списку администраторов из настроек.</li>
 * </ul>
 */
public class TaskManagerBot {

    private static final Logger logger = LoggerFactory.getLogger(TaskManagerBot.class);

    private final Long groupId;
    private final String accessToken;
    private final HttpClient httpClient;
    private final DialogManager dialogManager;
    private final UserService userService;
    private final Set<Long> adminIds;
    private final Gson gson = new Gson();
    private final String mainKeyboardJson;

    public TaskManagerBot(Long groupId, String accessToken,
                          TaskService taskService, UserService userService) {
        this(groupId, accessToken, taskService, userService, Set.of());
    }

    public TaskManagerBot(Long groupId, String accessToken,
                          TaskService taskService, UserService userService,
                          Set<Long> adminIds) {
        this.groupId = groupId;
        this.accessToken = accessToken.trim();
        this.httpClient = HttpClient.newHttpClient();
        this.userService = userService;
        this.dialogManager = new DialogManager(taskService, userService);
        this.adminIds = adminIds == null ? Set.of() : Set.copyOf(adminIds);
        this.mainKeyboardJson = buildMainKeyboard();
        logger.info("Бот создан. groupId={}, администраторов: {}", groupId, this.adminIds.size());
    }

    public Long getGroupId() { return groupId; }
    public String getAccessToken() { return accessToken; }
    public Set<Long> getAdminIds() { return adminIds; }

    public void handleRawUpdate(JsonObject rawUpdate) {
        VkUpdate update = gson.fromJson(rawUpdate, VkUpdate.class);

        if (update.isMessageAllow()) {
            int userId = update.getAllowUserId();
            if (userId > 0) {
                ensureUserRegistered(userId);
                sendStartMessage(userId);
            }
            return;
        }

        if (!update.isMessageNew()) return;

        VkMessage message = update.getMessage();
        if (message == null || message.text == null || message.text.isBlank()) return;

        // Сообщения от сообществ и ботов имеют отрицательный from_id — игнорируем
        if (message.from_id <= 0) return;

        long actorId = message.from_id;
        long peerId = message.peer_id;

        logger.info("Сообщение от {} (peerId={}): {}", actorId, peerId, message.text);

        User user = ensureUserRegistered(actorId);
        String text = message.text.trim();
        CommandType commandType = resolveCommand(text);

        if (commandType == CommandType.START) {
            sendMainMenu(peerId);
            return;
        }

        String response = dialogManager.processCommand(user.id(), commandType, text);
        sendMessage((int) peerId, response, mainKeyboardJson);
    }

    private CommandType resolveCommand(String text) {
        if (text.contains("All tasks") || text.contains("Все задачи")) {
            return CommandType.LIST;
        }
        if (text.contains("My tasks") || text.contains("Мои задачи")) {
            return CommandType.MY_TASKS;
        }
        if (text.contains("Overdue") || text.contains("Просроченные")) {
            return CommandType.OVERDUE;
        }
        if (text.contains("Help") || text.contains("Помощь")) {
            return CommandType.HELP;
        }
        return CommandParser.fromButtonText(text);
    }

    /**
     * Возвращает пользователя для VK-аккаунта, при необходимости регистрируя его.
     *
     * <p>Идентификатор пользователя в приложении совпадает с VK ID,
     * поэтому у каждого аккаунта свой профиль, роль и список задач.
     */
    private User ensureUserRegistered(long vkUserId) {
        User existing = userService.findById(vkUserId);
        if (existing != null) {
            return promoteIfAdmin(existing);
        }

        try {
            User created = userService.getOrCreate(vkUserId, "user_" + vkUserId, roleForNewUser(vkUserId));
            logger.info("Зарегистрирован новый пользователь: id={}, username={}, role={}",
                    created.id(), created.username(), created.role());
            return created;
        } catch (RuntimeException e) {
            // Параллельные сообщения от одного аккаунта: пользователь мог уже создаться
            User registered = userService.findById(vkUserId);
            if (registered != null) {
                return promoteIfAdmin(registered);
            }
            throw e;
        }
    }

    /**
     * Роль нового пользователя: администраторы из настроек — менеджеры.
     * Если список администраторов не задан, сохраняется старое правило:
     * первый зарегистрировавшийся — менеджер, остальные — исполнители.
     */
    private Role roleForNewUser(long vkUserId) {
        if (adminIds.contains(vkUserId)) {
            return Role.MANAGER;
        }
        return adminIds.isEmpty() ? null : Role.EXECUTOR;
    }

    /**
     * Повышает до менеджера, если аккаунт добавлен в список администраторов.
     */
    private User promoteIfAdmin(User user) {
        if (adminIds.contains(user.id()) && user.role() != Role.MANAGER) {
            logger.info("Пользователь {} повышен до менеджера", user.id());
            return userService.save(user.withRole(Role.MANAGER));
        }
        return user;
    }

    private void sendStartMessage(int peerId) {
        String startKeyboard = VkKeyboardBuilder.create()
                .oneTime(true)
                .addRow()
                .addTextButton(Messages.get("vk.btn_start"), "positive")
                .build();
        sendMessage(peerId, Messages.get("vk.start_welcome"), startKeyboard);
    }

    private void sendMainMenu(long peerId) {
        sendMessage((int) peerId, Messages.get("vk.menu_main"), mainKeyboardJson);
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
