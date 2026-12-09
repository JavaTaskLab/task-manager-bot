package com.taskmanager.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.Scanner;

/**
 * Loads application translations from a package-specific classpath location.
 * The root-level resource is kept as a compatibility fallback for older builds.
 */
public final class Messages {
    private static volatile JsonObject data = new JsonObject();
    private static volatile String currentLang = "ru";

    private Messages() { }

    public static synchronized void setLocale(String langCode) {
        String normalized = langCode == null ? "ru" : langCode.trim().toLowerCase(Locale.ROOT);
        if (!normalized.equals("ru") && !normalized.equals("en")) {
            normalized = "ru";
        }
        currentLang = normalized;
        String fileName = "messages_" + normalized + ".json";
        String packagePath = "/com/taskmanager/messages/" + fileName;
        String rootPath = "/" + fileName;

        try (InputStream is = openResource(packagePath, rootPath)) {
            if (is == null) {
                data = new JsonObject();
                System.err.println("[Messages] Translation resource not found: " + fileName);
                return;
            }
            try (Scanner scanner = new Scanner(is, StandardCharsets.UTF_8).useDelimiter("\\A")) {
                String json = scanner.hasNext() ? scanner.next() : "{}";
                JsonObject loaded = JsonParser.parseString(json).getAsJsonObject();
                validateKeyboardLabels(loaded, normalized);
                data = loaded;
                System.err.println("[Messages] Loaded " + fileName + " from " + packagePath);
            }
        } catch (Exception e) {
            data = new JsonObject();
            System.err.println("[Messages] Failed to load " + fileName + ": " + e.getMessage());
        }
    }

    private static InputStream openResource(String packagePath, String rootPath) {
        InputStream is = Messages.class.getResourceAsStream(packagePath);
        if (is == null) {
            is = Messages.class.getResourceAsStream(rootPath);
        }
        if (is == null) {
            ClassLoader loader = Messages.class.getClassLoader();
            if (loader != null) {
                is = loader.getResourceAsStream(packagePath.substring(1));
                if (is == null) is = loader.getResourceAsStream(rootPath.substring(1));
            }
        }
        return is;
    }

    private static void validateKeyboardLabels(JsonObject loaded, String lang) {
        String[] keys = {"btn_start", "btn_help", "btn_my_tasks", "btn_all_tasks", "btn_overdue"};
        JsonElement vk = loaded.get("vk");
        if (vk == null || !vk.isJsonObject()) {
            throw new IllegalStateException("Missing object 'vk' in messages_" + lang + ".json");
        }
        for (String key : keys) {
            if (!vk.getAsJsonObject().has(key) || vk.getAsJsonObject().get(key).isJsonNull()) {
                throw new IllegalStateException("Missing translation: vk." + key);
            }
        }
    }

    public static String get(String path, Object... args) {
        String rawValue = getRaw(path);
        if (rawValue == null) rawValue = builtInFallback(path);
        if (rawValue == null) return "!" + path + "!";
        return args.length > 0 ? MessageFormat.format(rawValue, args) : rawValue;
    }

    private static String getRaw(String path) {
        if (path == null || path.isBlank()) return null;
        String[] parts = path.split("\\.");
        JsonElement current = data;
        for (String part : parts) {
            if (current == null || !current.isJsonObject()) return null;
            current = current.getAsJsonObject().get(part);
        }
        if (current == null || current.isJsonNull()) return null;
        if (current.isJsonArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonElement el : current.getAsJsonArray()) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(el.getAsString());
            }
            return sb.toString();
        }
        return current.isJsonPrimitive() ? current.getAsString() : null;
    }

    /** Emergency UI labels so the keyboard never exposes internal translation keys. */
    private static String builtInFallback(String path) {
        boolean ru = "ru".equals(currentLang);
        return switch (path) {
            case "vk.btn_start" -> ru ? "🏠 Начать" : "🏠 Start";
            case "vk.btn_help" -> ru ? "❓ Помощь" : "❓ Help";
            case "vk.btn_my_tasks" -> ru ? "📋 Мои задачи" : "📋 My tasks";
            case "vk.btn_all_tasks" -> ru ? "📊 Все задачи" : "📊 All tasks";
            case "vk.btn_overdue" -> ru ? "⚠️ Просроченные" : "⚠️ Overdue";
            case "vk.menu_main" -> ru ? "Выберите действие:" : "Choose an action:";
            case "dialog.my_tasks_empty" -> ru ? "📭 У вас нет задач." : "📭 You have no tasks.";
            case "dialog.list_empty" -> ru ? "📭 Задач нет." : "📭 No tasks.";
            case "dialog.workspace_info" -> ru ? "🏷 Рабочее пространство: {0}\nТип: {1}\nID: {2}\nУчастников: {3}" : "🏷 Workspace: {0}\nType: {1}\nID: {2}\nMembers: {3}";
            case "dialog.workspace_members_header" -> ru ? "👥 Участники рабочего пространства:" : "👥 Workspace members:";
            case "dialog.workspace_member_line" -> ru ? "• {0} (VK ID: {1}) — {2}" : "• {0} (VK ID: {1}) — {2}";
            case "dialog.workspace_my_role" -> ru ? "Ваша роль в этом пространстве: {0}" : "Your role in this workspace: {0}";
            case "dialog.workspace_myname_usage" -> ru ? "Использование: /myname \"Новое имя\"" : "Usage: /myname \"New name\"";
            case "dialog.workspace_myname_success" -> ru ? "Ваше отображаемое имя: {0}" : "Your display name is now: {0}";
            case "dialog.workspace_rename_usage" -> ru ? "Использование: /rename <VK_ID> \"Имя\"" : "Usage: /rename <VK_ID> \"Name\"";
            case "dialog.workspace_rename_success" -> ru ? "Имя участника {1} изменено на «{0}»." : "Display name for member {1} changed to “{0}”.";
            case "dialog.task_delete_usage" -> ru ? "Использование: /delete <ID>" : "Usage: /delete <ID>";
            case "dialog.task_archived_success" -> ru ? "Задача #{0} «{1}» перемещена в архив. Восстановить: /restore {0}" : "Task #{0} “{1}” archived. Restore: /restore {0}";
            case "dialog.task_restore_usage" -> ru ? "Использование: /restore <ID>" : "Usage: /restore <ID>";
            case "dialog.task_restored_success" -> ru ? "Задача #{0} «{1}» восстановлена." : "Task #{0} “{1}” restored.";
            case "dialog.task_archive_header" -> ru ? "Архив задач:" : "Archived tasks:";
            case "dialog.task_archive_item" -> "• #{0} — {1}";
            case "dialog.task_archive_empty" -> ru ? "Архив задач пуст." : "The task archive is empty.";
            case "dialog.task_purge_usage" -> ru ? "Использование: /purge <ID> — окончательно удалить архивную задачу" : "Usage: /purge <ID> — permanently delete an archived task";
            case "dialog.task_purge_confirm" -> ru ? "⚠️ Окончательно удалить задачу #{0} «{1}»?\nЭто действие нельзя отменить. Подтвердите кнопкой ниже." : "⚠️ Permanently delete task #{0} “{1}”?\nThis cannot be undone. Confirm using the button below.";
            case "dialog.task_purge_success" -> ru ? "🗑 Задача #{0} «{1}» окончательно удалена." : "🗑 Task #{0} “{1}” was permanently deleted.";
            case "dialog.task_purge_cancelled" -> ru ? "Удаление отменено. Задача осталась в архиве." : "Deletion cancelled. The task remains in the archive.";
            case "vk.btn_purge_confirm" -> ru ? "🗑 Удалить навсегда" : "🗑 Delete permanently";
            case "vk.btn_purge_cancel" -> ru ? "Отмена" : "Cancel";
            default -> null;
        };
    }
}
