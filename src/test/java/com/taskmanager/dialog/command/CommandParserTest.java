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
    }

    @Test
    @DisplayName("возвращает UNKNOWN для пустых и неизвестных строк")
    void handlesUnknownAndBlank() {
        assertEquals(CommandType.UNKNOWN, CommandParser.fromButtonText(null));
        assertEquals(CommandType.UNKNOWN, CommandParser.fromButtonText("   "));
        assertEquals(CommandType.UNKNOWN, CommandParser.fromButtonText("abracadabra"));
    }
}
