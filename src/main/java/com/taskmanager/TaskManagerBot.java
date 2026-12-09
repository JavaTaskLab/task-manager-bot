package com.taskmanager;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.taskmanager.dialog.DialogManager;
import com.taskmanager.dialog.command.CommandParser;
import com.taskmanager.dialog.command.CommandType;
import com.taskmanager.model.Role;
import com.taskmanager.model.Task;
import com.taskmanager.model.User;
import com.taskmanager.model.Workspace;
import com.taskmanager.model.WorkspaceMember;
import com.taskmanager.workspace.WorkspaceService;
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
import java.util.stream.Collectors;
import java.util.concurrent.ThreadLocalRandom;

/**
 * VK-бот сообщества.
 *
 * <p>Поддерживает несколько аккаунтов одновременно:
 * <ul>
 *   <li>автор сообщения определяется по {@code from_id}, ответ отправляется в {@code peer_id};</li>
 *   <li>личные диалоги и общие беседы получают разные {@code Workspace};</li>
 *   <li>роль берётся из членства в текущем пространстве, а не из глобального профиля;</li>
 *   <li>системные администраторы из настроек получают роль менеджера в текущем пространстве.</li>
 * </ul>
 */
public class TaskManagerBot {

    private static final Logger logger = LoggerFactory.getLogger(TaskManagerBot.class);

    private final Long groupId;
    private final String accessToken;
    private final HttpClient httpClient;
    private final UserService userService;
    private final TaskService taskService;
    private final WorkspaceService workspaceService;
    private final Set<Long> adminIds;
    private final Gson gson = new Gson();
    private final String mainKeyboardJson;

    public TaskManagerBot(Long groupId, String accessToken,
                          TaskService taskService, UserService userService) {
        this(groupId, accessToken, taskService, userService, new WorkspaceService(), Set.of());
    }

    public TaskManagerBot(Long groupId, String accessToken,
                          TaskService taskService, UserService userService,
                          Set<Long> adminIds) {
        this(groupId, accessToken, taskService, userService, new WorkspaceService(), adminIds);
    }

    public TaskManagerBot(Long groupId, String accessToken, TaskService taskService,
                          UserService userService, WorkspaceService workspaceService,
                          Set<Long> adminIds) {
        this.groupId = groupId;
        this.accessToken = accessToken.trim();
        this.httpClient = HttpClient.newHttpClient();
        this.userService = userService;
        this.taskService = taskService;
        this.workspaceService = workspaceService;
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
        if (message == null) return;
        String incomingText = resolveIncomingText(message);
        if (incomingText == null || incomingText.isBlank()) return;

        // Сообщения от сообществ и ботов имеют отрицательный from_id — игнорируем
        if (message.from_id <= 0) return;

        long actorId = message.from_id;
        long peerId = message.peer_id;

        logger.info("Сообщение от {} (peerId={}): {}", actorId, peerId, incomingText);

        User user = ensureUserRegistered(actorId);
        boolean groupConversation = isGroupPeerId(peerId);

        // В личке peer_id — VK ID пользователя: создаётся отдельное личное пространство.
        // В беседе peer_id общий для чата: все участники работают в одном пространстве.
        Workspace workspace = workspaceService.getOrCreate(peerId, actorId, groupConversation);
        WorkspaceMember member = adminIds.contains(actorId)
                ? workspaceService.ensureManager(workspace, actorId)
                : workspaceService.ensureMember(workspace, actorId);

        if (member == null) {
            sendMessage((int) peerId, Messages.get("dialog.workspace_not_member"), mainKeyboardJson);
            return;
        }

        Set<Long> memberIds = workspaceService.members(workspace.id()).stream()
                .map(WorkspaceMember::userId).collect(Collectors.toSet());
        TaskService scopedTaskService = taskService.inWorkspace(workspace.id(), member.role(), memberIds);
        DialogManager scopedDialogManager = new DialogManager(scopedTaskService, userService,
                workspaceService, workspace, member.role());

        String text = incomingText.trim();
        CommandType commandType = resolveCommand(text);
        if (commandType == CommandType.START) {
            sendMainMenu(peerId);
            return;
        }

        String response = scopedDialogManager.processCommand(user.id(), commandType, text);
        String responseKeyboard = mainKeyboardJson;
        Long purgePreviewId = purgePreviewId(text, commandType);
        if (purgePreviewId != null) {
            try {
                Task archivedTask = scopedTaskService.getArchivedTaskForPurge(purgePreviewId, actorId);
                responseKeyboard = buildPurgeConfirmationKeyboard(archivedTask.id());
            } catch (RuntimeException ignored) {
                // The normal DialogManager response already contains the authorization/validation error.
            }
        }
        sendMessage((int) peerId, response, responseKeyboard);
    }

    private String resolveIncomingText(VkMessage message) {
        if (message.payload != null && !message.payload.isBlank()) {
            try {
                JsonElement payload = JsonParser.parseString(message.payload);
                if (payload.isJsonObject()) {
                    JsonElement command = payload.getAsJsonObject().get("command");
                    if (command != null && command.isJsonPrimitive()) {
                        String value = command.getAsString();
                        if (value != null && !value.isBlank()) return value;
                    }
                }
            } catch (RuntimeException e) {
                logger.debug("Не удалось разобрать payload кнопки VK: {}", e.getMessage());
            }
        }
        return message.text;
    }

    private Long purgePreviewId(String text, CommandType type) {
        if (type != CommandType.PURGE) return null;
        String[] parts = text.strip().split("\\s+");
        if (parts.length != 2 || !parts[1].matches("\\d+")) return null;
        try { return Long.parseLong(parts[1]); }
        catch (NumberFormatException ignored) { return null; }
    }

    private String buildPurgeConfirmationKeyboard(Long taskId) {
        return VkKeyboardBuilder.create()
                .oneTime(true)
                .addRow()
                .addTextButton(Messages.get("vk.btn_purge_confirm"), "negative", "/purge " + taskId + " confirm")
                .addRow()
                .addTextButton(Messages.get("vk.btn_purge_cancel"), "secondary", "/purge " + taskId + " cancel")
                .build();
    }

    /** По контракту VK peer_id беседы начинается с 2_000_000_000. */
    private boolean isGroupPeerId(long peerId) {
        return peerId >= 2_000_000_000L;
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
