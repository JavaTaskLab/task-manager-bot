package com.taskmanager.dialog.command;

import com.taskmanager.util.Messages;

public class CommandParser {
    public static CommandType fromId(int id) {
        for (CommandType cmd : CommandType.values()) if (cmd.getId() == id) return cmd;
        return CommandType.UNKNOWN;
    }

    public static CommandType fromButtonText(String buttonText) {
        if (buttonText == null || buttonText.isBlank()) return CommandType.UNKNOWN;
        for (CommandType cmd : CommandType.values()) {
            if (cmd == CommandType.UNKNOWN) continue;
            String localizedText = Messages.get("vk.btn_" + cmd.name().toLowerCase());
            if (buttonText.equals(localizedText)) return cmd;
        }
        return fromText(buttonText);
    }

    public static CommandType fromText(String text) {
        if (text == null || text.isBlank()) return CommandType.UNKNOWN;
        String word = text.strip().toLowerCase().split("\\s+")[0];
        return switch (word) {
            case "start", "/start" -> CommandType.START;
            case "help", "/help" -> CommandType.HELP;
            case "create", "/create" -> CommandType.CREATE;
            case "describe", "/describe" -> CommandType.DESCRIBE;
            case "assign", "/assign" -> CommandType.ASSIGN;
            case "status", "/status" -> CommandType.STATUS;
            case "my", "/my", "mytasks", "/mytasks", "my_tasks", "/my_tasks" -> CommandType.MY_TASKS;
            case "deadline", "/deadline" -> CommandType.DEADLINE;
            case "overdue", "/overdue" -> CommandType.OVERDUE;
            case "list", "/list" -> CommandType.LIST;
            case "show", "/show" -> CommandType.SHOW;
            case "subtask", "/subtask" -> CommandType.SUBTASK;
            case "depend", "/depend" -> CommandType.DEPEND;
            case "whoami", "/whoami", "profile", "/profile", "who" -> CommandType.WHOAMI;
            case "workspace", "/workspace" -> CommandType.WORKSPACE;
            case "members", "/members" -> CommandType.MEMBERS;
            case "invite", "/invite" -> CommandType.INVITE;
            case "role", "/role" -> CommandType.ROLE;
            case "remove", "/remove" -> CommandType.REMOVE;
            case "leave", "/leave" -> CommandType.LEAVE;
            case "myrole", "/myrole" -> CommandType.MYROLE;
            case "myname", "/myname" -> CommandType.MYNAME;
            case "rename", "/rename" -> CommandType.RENAME;
            case "delete", "/delete", "archive", "/archive" -> CommandType.DELETE;
            case "restore", "/restore" -> CommandType.RESTORE;
            case "archived", "/archived", "archive_list", "/archive_list" -> CommandType.ARCHIVED;
            case "purge", "/purge" -> CommandType.PURGE;
            default -> CommandType.UNKNOWN;
        };
    }
}
