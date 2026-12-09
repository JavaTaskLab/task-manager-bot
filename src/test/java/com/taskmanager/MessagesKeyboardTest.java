package com.taskmanager;

import com.taskmanager.util.Messages;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

@DisplayName("Messages — VK keyboard labels")
class MessagesKeyboardTest {
    @Test
    void russianKeyboardLabelsAreRestored() {
        Messages.setLocale("ru");
        assertEquals("📋 Мои задачи", Messages.get("vk.btn_my_tasks"));
        assertEquals("📊 Все задачи", Messages.get("vk.btn_all_tasks"));
        assertEquals("⚠️ Просроченные", Messages.get("vk.btn_overdue"));
        assertEquals("❓ Помощь", Messages.get("vk.btn_help"));
        assertFalse(Messages.get("dialog.my_tasks_empty").startsWith("!"));
    }

    @Test
    void englishKeyboardLabelsAreRestored() {
        Messages.setLocale("en");
        assertEquals("📋 My tasks", Messages.get("vk.btn_my_tasks"));
        assertEquals("📊 All tasks", Messages.get("vk.btn_all_tasks"));
        assertEquals("⚠️ Overdue", Messages.get("vk.btn_overdue"));
        assertEquals("❓ Help", Messages.get("vk.btn_help"));
    }
}
