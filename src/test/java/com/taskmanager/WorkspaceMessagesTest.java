package com.taskmanager;

import com.taskmanager.util.Messages;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Messages — workspace translations")
class WorkspaceMessagesTest {
    private static final String[] WORKSPACE_KEYS = {
            "dialog.workspace_help",
            "dialog.workspace_info",
            "dialog.workspace_type_group",
            "dialog.workspace_type_personal",
            "dialog.workspace_members_header",
            "dialog.workspace_member_line",
            "dialog.workspace_members_empty",
            "dialog.workspace_my_role",
            "dialog.workspace_not_available",
            "dialog.workspace_not_member",
            "dialog.workspace_not_member_short",
            "dialog.workspace_group_only",
            "dialog.workspace_invite_usage",
            "dialog.workspace_invite_success",
            "dialog.workspace_role_usage",
            "dialog.workspace_role_success",
            "dialog.workspace_remove_usage",
            "dialog.workspace_remove_success",
            "dialog.workspace_leave_success",
            "dialog.workspace_target_not_found",
            "dialog.workspace_myname_usage",
            "dialog.workspace_myname_success",
            "dialog.workspace_rename_usage",
            "dialog.workspace_rename_success",
            "dialog.task_delete_usage",
            "dialog.task_archived_success",
            "dialog.task_restore_usage",
            "dialog.task_restored_success",
            "dialog.task_archive_header",
            "dialog.task_archive_item",
            "dialog.task_archive_empty",
            "dialog.task_purge_usage",
            "dialog.task_purge_confirm",
            "dialog.task_purge_success",
            "dialog.task_purge_cancelled"
    };

    @Test
    void russianWorkspaceMessagesAreTranslated() {
        assertNoMissingTranslations("ru");
        assertTrue(Messages.get("dialog.workspace_info",
                "VK беседа 2000000123", "Общая беседа VK", 1, 2).contains("Участников: 2"));
        assertTrue(Messages.get("dialog.workspace_member_line",
                "user_100", 100, "Исполнитель").contains("Исполнитель"));
        assertTrue(Messages.get("dialog.task_purge_confirm", 15, "Отчёт", 15).contains("Отчёт"));
    }

    @Test
    void englishWorkspaceMessagesAreTranslated() {
        assertNoMissingTranslations("en");
        assertTrue(Messages.get("dialog.workspace_info",
                "VK conversation 2000000123", "VK group conversation", 1, 2).contains("Members: 2"));
        assertTrue(Messages.get("dialog.task_purge_confirm", 15, "Report", 15).contains("Report"));
    }

    private void assertNoMissingTranslations(String locale) {
        Messages.setLocale(locale);
        for (String key : WORKSPACE_KEYS) {
            assertFalse(Messages.get(key).startsWith("!"),
                    () -> "Missing " + locale + " translation: " + key);
        }
    }
}
