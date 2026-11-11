package com.taskmanager.vk;

import com.taskmanager.util.Messages;

public class ButtonMapper {
    public static String toCommand(String buttonText) {
        // Сравниваем с переведенными строками кнопок
        if (buttonText.equals(Messages.get("vk.btn_start"))) return "/start";
        if (buttonText.equals(Messages.get("vk.btn_my_tasks"))) return "my tasks";
        if (buttonText.equals(Messages.get("vk.btn_all_tasks"))) return "list";
        if (buttonText.equals(Messages.get("vk.btn_overdue"))) return "overdue";
        if (buttonText.equals(Messages.get("vk.btn_help"))) return "/help";

        // Обычный текст (например, "create ...") передаем как есть
        return buttonText;
    }
}