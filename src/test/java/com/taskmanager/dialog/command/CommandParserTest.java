package com.taskmanager.dialog.command;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("CommandParser — парсинг команд и кнопок")
class CommandParserTest {

    @Test
    @DisplayName("распознаёт текстовые команды")
    void parsesTextCommands() {
        assertEquals(CommandType.CREATE, CommandParser.fromButtonText("create \"Задача\""));
        assertEquals(CommandType.DESCRIBE, CommandParser.fromButtonText("describe 1 \"Текст\""));
        assertEquals(CommandType.ASSIGN, CommandParser.fromButtonText("assign 1 @user"));
        assertEquals(CommandType.STATUS, CommandParser.fromButtonText("status 1 done"));
        assertEquals(CommandType.DEADLINE, CommandParser.fromButtonText("deadline 1 2026-12-01"));
        assertEquals(CommandType.MY_TASKS, CommandParser.fromButtonText("my tasks"));
        assertEquals(CommandType.LIST, CommandParser.fromButtonText("list"));
        assertEquals(CommandType.SHOW, CommandParser.fromButtonText("show 1"));
        assertEquals(CommandType.OVERDUE, CommandParser.fromButtonText("overdue"));
        assertEquals(CommandType.SUBTASK, CommandParser.fromButtonText("subtask 1 2"));
        assertEquals(CommandType.DEPEND, CommandParser.fromButtonText("depend 1 2"));
        assertEquals(CommandType.HELP, CommandParser.fromButtonText("/help"));
        assertEquals(CommandType.START, CommandParser.fromButtonText("start"));
        assertEquals(CommandType.WORKSPACE, CommandParser.fromButtonText("/workspace"));
        assertEquals(CommandType.MEMBERS, CommandParser.fromButtonText("/members"));
        assertEquals(CommandType.INVITE, CommandParser.fromButtonText("/invite 123"));
        assertEquals(CommandType.ROLE, CommandParser.fromButtonText("/role 123 observer"));
        assertEquals(CommandType.REMOVE, CommandParser.fromButtonText("/remove 123"));
        assertEquals(CommandType.LEAVE, CommandParser.fromButtonText("/leave"));
        assertEquals(CommandType.MYROLE, CommandParser.fromButtonText("/myrole"));
        assertEquals(CommandType.MYNAME, CommandParser.fromButtonText("/myname \"Алекс\""));
        assertEquals(CommandType.RENAME, CommandParser.fromButtonText("/rename 123 \"Алекс\""));
        assertEquals(CommandType.DELETE, CommandParser.fromButtonText("/delete 15"));
        assertEquals(CommandType.RESTORE, CommandParser.fromButtonText("/restore 15"));
        assertEquals(CommandType.ARCHIVED, CommandParser.fromButtonText("/archived"));
        assertEquals(CommandType.PURGE, CommandParser.fromButtonText("/purge 15"));
        assertEquals(CommandType.PURGE, CommandParser.fromButtonText("/purge 15 confirm"));
        assertEquals(CommandType.CREATE, CommandParser.fromButtonText("/create \"Задача\""));
        assertEquals(CommandType.DESCRIBE, CommandParser.fromButtonText("/describe 1 \"Текст\""));
        assertEquals(CommandType.ASSIGN, CommandParser.fromButtonText("/assign 1 123"));
        assertEquals(CommandType.STATUS, CommandParser.fromButtonText("/status 1 done"));
        assertEquals(CommandType.MY_TASKS, CommandParser.fromButtonText("/my tasks"));
        assertEquals(CommandType.MY_TASKS, CommandParser.fromButtonText("/mytasks"));
        assertEquals(CommandType.DEADLINE, CommandParser.fromButtonText("/deadline 1 2026-12-10"));
        assertEquals(CommandType.OVERDUE, CommandParser.fromButtonText("/overdue"));
        assertEquals(CommandType.LIST, CommandParser.fromButtonText("/list"));
        assertEquals(CommandType.SHOW, CommandParser.fromButtonText("/show 1"));
        assertEquals(CommandType.SUBTASK, CommandParser.fromButtonText("/subtask 1 2"));
        assertEquals(CommandType.DEPEND, CommandParser.fromButtonText("/depend 1 2"));
    }

    @Test
    @DisplayName("возвращает UNKNOWN для пустых и неизвестных строк")
    void handlesUnknownAndBlank() {
        assertEquals(CommandType.UNKNOWN, CommandParser.fromButtonText(null));
        assertEquals(CommandType.UNKNOWN, CommandParser.fromButtonText("   "));
        assertEquals(CommandType.UNKNOWN, CommandParser.fromButtonText("abracadabra"));
    }
}
