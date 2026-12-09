
package com.taskmanager.model;

import com.taskmanager.util.Messages;
import java.util.Locale;

/**
 * Статусы задачи.
 *
 * Жизненный цикл:
 * BACKLOG → TO_DO → IN_PROGRESS → REVIEW → DONE
 *                      ↕
 *                   BLOCKED
 */
public enum TaskStatus {

    BACKLOG("В бэклоге"),
    TO_DO("К выполнению"),
    IN_PROGRESS("В работе"),
    REVIEW("На проверке"),
    DONE("Завершена"),
    BLOCKED("Заблокирована");

    private final String displayName;

    TaskStatus(String displayName) {
        this.displayName = displayName;
    }

    /**
     * Возвращает название статуса на выбранном языке.
     * Если перевод отсутствует, используется русский вариант.
     */
    public String getDisplayName() {
        String key = "status." + name().toLowerCase(Locale.ROOT);
        String translated = Messages.get(key);

        if (translated == null
                || translated.isBlank()
                || translated.equals("!" + key + "!")) {
            return displayName;
        }

        return translated;
    }

    /**
     * Финальный статус?
     */
    public boolean isFinal() {
        return this == DONE;
    }

    /**
     * Активная работа?
     */
    public boolean isActive() {
        return this == IN_PROGRESS;
    }

    /**
     * Задача открыта?
     */
    public boolean isOpen() {
        return this != DONE;
    }

    /**
     * Можно ли начать работу?
     */
    public boolean canStart() {
        return this == TO_DO || this == BACKLOG;
    }

    /**
     * Проверка допустимости перехода.
     */
    public boolean canTransitionTo(TaskStatus newStatus) {
        if (newStatus == null) return false;
        if (this == newStatus) return false;

        return switch (this) {
            case BACKLOG -> newStatus == TO_DO;
            case TO_DO ->
                    newStatus == IN_PROGRESS || newStatus == BACKLOG;
            case IN_PROGRESS ->
                    newStatus == REVIEW
                    || newStatus == BLOCKED
                    || newStatus == TO_DO;
            case REVIEW ->
                    newStatus == DONE || newStatus == IN_PROGRESS;
            case BLOCKED ->
                    newStatus == IN_PROGRESS || newStatus == TO_DO;
            case DONE -> false;
        };
    }

    /**
     * Преобразование строки в статус.
     */
    public static TaskStatus fromString(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                    "Статус не может быть пустым"
            );
        }

        try {
            return TaskStatus.valueOf(
                    value.strip().toUpperCase(Locale.ROOT)
            );
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "Неизвестный статус: " + value
            );
        }
    }
}
