package com.taskmanager.dialog.command;

import com.taskmanager.util.Messages;

public class CommandParser {

    /**
     * Поиск команды по её ID.
     */
    public static CommandType fromId(int id) {
        for (CommandType cmd : CommandType.values()) {
            if (cmd.getId() == id) {
                return cmd;
            }
        }
        return CommandType.UNKNOWN;
    }

    /**
     * Поиск команды по тексту кнопки (зависит от текущего языка).
     */
    public static CommandType fromButtonText(String buttonText) {
        if (buttonText == null || buttonText.isBlank()) return CommandType.UNKNOWN;

        for (CommandType cmd : CommandType.values()) {
            if (cmd == CommandType.UNKNOWN) continue;

            // Формируем ключ, например: "vk.btn_my_tasks"
            String messageKey = "vk.btn_" + cmd.name().toLowerCase();
            String localizedText = Messages.get(messageKey);

            if (buttonText.equals(localizedText)) {
                return cmd;
            }
        }

        // Если это не кнопка, проверяем, может это текстовая команда
        return fromText(buttonText);
    }

    /**
     * Поиск команды по текстовой команде (ввод с клавиатуры).
     */
    public static CommandType fromText(String text) {
        if (text == null || text.isBlank()) return CommandType.UNKNOWN;

        String commandWord = text.strip().toLowerCase().split("\\s+")[0];

        return switch (commandWord) {
            case "start", "/start" -> CommandType.START;
            case "help", "/help"   -> CommandType.HELP;
            case "create"          -> CommandType.CREATE;
            case "describe"        -> CommandType.DESCRIBE;
            case "assign"          -> CommandType.ASSIGN;
            case "status"          -> CommandType.STATUS;
            case "my"              -> CommandType.MY_TASKS;
            case "deadline"        -> CommandType.DEADLINE;
            case "overdue"         -> CommandType.OVERDUE;
            case "list"            -> CommandType.LIST;
            case "show"            -> CommandType.SHOW;
            case "subtask"         -> CommandType.SUBTASK;
            case "depend"          -> CommandType.DEPEND;
            case "whoami", "/whoami", "profile", "/profile", "who" -> CommandType.WHOAMI;
            default                -> CommandType.UNKNOWN;
        };
    }
}