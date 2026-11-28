package com.taskmanager.dialog.command;

public enum CommandType {
    START(1),
    HELP(2),
    CREATE(3),
    DESCRIBE(4),
    ASSIGN(5),
    STATUS(6),
    MY_TASKS(7),
    DEADLINE(8),
    OVERDUE(9),
    LIST(10),
    SHOW(11),
    SUBTASK(12),
    DEPEND(13),
    WHOAMI(14),
    UNKNOWN(0);

    private final int id;

    CommandType(int id) {
        this.id = id;
    }

    public int getId() {
        return id;
    }
}